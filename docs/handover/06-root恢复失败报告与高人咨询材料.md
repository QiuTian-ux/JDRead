# 06 · root 恢复失败报告（供专家审阅）+ 可行路径

> 设备：JDRead1（文石/Onyx 代工，飞思卡尔 i.MX6 单核，安卓 4.4.2 / API19，
> 内核 `3.0.35 #1 PREEMPT Wed Dec 16 02:11:19 CST 2020`，SELinux **Disabled**，固件 JDR6.C1.202012160210，ro.build.tags=dev-keys）
> 目标：恢复 root（KingUser su 授权链断裂）。
> 本机特性：出厂即预装 KingRoot 5.3.6（root 为出厂状态）；触摸屏已被我们自己禁用（/system/etc/install-recovery.sh 尾部开机 chmod 000 /dev/input/event1）；当前已有蓝牙键鼠可用。

---

## 一、root 断因

为消除 KingRoot 后台常驻（省电），将其主程序与引导件锁死：

- `/system/app/Kinguser.apk` → chmod 000 + chattr +i
- `/data/data/com.kingroot.kinguser/applib/` 下 kd / ktools / iscan / krdem / tools / tm.dex → chmod 000 + chattr +i（目录亦 +i）

su 本体 = `/system/xbin/ku.sud`（setuid-root，**完好未动**），其授权流程需要连接 KingUser UI
（抽象 socket `@com.kingroot.kinguser.su.379`），App 无法运行（APK 不可读）→ 32 秒超时 → 拒绝授权。

死锁核心：解锁上述文件需要 root（chattr -i / chmod 需要 CAP_LINUX_IMMUTABLE/属主）。

## 二、已尝试通道与失败原因（11 条）

| # | 通道 | 失败原因（实证） |
| --- | --- | --- |
| 1 | dirtycow（CVE-2016-5195） | 内核已修补：自编静态 ARM racer（zig cc 交叉编译），4 字节/整页竞写多目标多分钟零命中。注意 sqlite3 "变化"为脚本匹配误报，实测文件未变 |
| 2 | CVE-2013-6282（ARM put_user/get_user） | 内核已修补：`setsockopt(SOL_IP, IP_TTL, 内核地址, 1)` 返回 EFAULT；对照组（用户地址）正常读出。18.9MB 内核镜像经此原语逐字节转储全为 0（/data/local/tmp/kdump.bin 可复核） |
| 3 | CVE-2014-3153（towelroot/futex） | 通用版（CUBE 移植）能编译运行，但其内核读写原语 `write/read_kernel_memory_by_pipe` = `write(pipefd[1], 内核地址, len)`——依赖的正是 #2 已修补的缺失 access_ok 路径 → EFAULT → 整链不可用（libexploit_utils/kernel_memory_by_pipe.c 源码确认） |
| 4 | recovery 手动刷包（testkey 自签 OTA） | 三重死：a) recovery 菜单在墨水屏**永不绘制**（白屏，多次进入确认，电源键=执行高亮项但看不见）；b) recovery 无 adbd；c) /cache 0770 system:cache，shell 与自装 app 均不可写，/cache/recovery/command 无法落地。另：otacerts.zip 内证书为**京东自有 dev 证书**（SHA1 5A:93:6B:CD...）≠ AOSP testkey（61:ED:37:7E...）——自签包即使触达也会被验签拒绝 |
| 5 | 重装 KingUser | 原版 = INSTALL_FAILED_UID_CHANGED（PM 记录已随 /system APK 不可读被丢弃，孤儿数据目录 uid 10003 被占用不复用）；versionCode 197 补丁版 = META-INF 签名校验失败（改 manifest 必破摘要，厂商私钥不可得） |
| 6 | pm enable 更新器 | **SecurityException**（logcat 实锤）：`Permission Denial: attempt to change component state from pid, uid=2000`——此固件 shell 无权改组件状态；组件级/包级/--user 0 均拒绝。早年"pm disable-user 成功"实为 force-stop 假象（enabled 从未变过，进程消失是 pkill 效果） |
| 7 | push_to_system（init 服务） | 4.4 的 ctl.start 不传参，脚本 $1 恒空空转 |
| 8 | krperm.txt（ku.sud 内置后门嫌疑） | `/data/local/tmp/krperm.txt`：7 种内容（2000/shell/100001/kingroot-dev/0/双行组合）含真实重启全部无效；ku.sud 内该字符串无指针/字面量/MOVW-MOVT 引用（三种扫描均无），解析函数未定位 |
| 9 | fb_mem（kernelchopper） | i.MX6 fb0 驱动 mmap 校验 offset（EINVAL），无法越界映射内核物理内存 |
| 10 | 京东阅读 App 内更新流程 | 固件 update.upx（350MB，md5 与官方一致）放 /sdcard 后 App 弹出「有1个更新已准备好，是否立即执行」——**检测正常**；但「立即执行」静默失败：安装任务交给更新器 com.onyx.android.update（处于 disabled 状态，#6 不可启用）→ ActivityNotFound 被吞 |
| 11 | 硬件/杂项 | sshd/dropbear 不存在；/data/rftesttool 不存在；/proc/kallsyms 全零；无 debuggable 包可 run-as；gdosd（自研 root 助手）命令解析为固定 case 无注入点；`adb reboot recovery` 两次实测**均未进入 recovery**（直接回正常系统——本机 recovery 只能靠不可见的途径？实际上 #4 的多次白屏应为 recovery 已进入但永不绘制） |

## 三、关键实测证据（复核用）

- `/data/local/tmp/kdump.bin`：18,982,252B 内核镜像转储（VA 0xc0008000..0xc122256c），全零读取 = #2 已修补的直接证据
- `/data/local/tmp/krui.log` + krui.jar：伪 UI 应答器实测——守护会连接 `com.kingroot.kinguser.ku_server` 发送请求帧（uid=2000/cmd/reply-socket 路径 `/dev/kinguser.req.cache/.socketXXXXXX`），应答 socket 权限 `srw------- u0_a3`：**决策写入者必须是 uid 10003**
- `dumpsys package com.onyx.android.update`：enabled=3（DISABLED_USER）；`pm enable` 被拒（SecurityException 见 logcat）
- `/proc/iomem`：System RAM 0x80000000-0xbcefffff，Kernel text 0x80036000（物理基址泄露可用，但无内核读写原语时无用）

## 四、剩余可行路径（按确定性排序）

1. **MfgTool 线刷（推荐，硬件级、绕开一切软件死锁）**
   - JDRead Venus（同机型）社区线刷教程：https://exkulo.github.io/2018/12/07/JDRead-Venus刷机/
   - 线刷包百度网盘：`pan.baidu.com/s/1vIHH1227zUewInwMGSS-mg` 提取码 `ay9w`（2018 年帖，链接有效性需实测）
   - 流程：关机 → 针戳 USB 口旁**刷机孔**进 i.MX6 串行下载模式 → MfgTool2.exe 识别 → Start 直刷 eMMC
   - 2018 线刷包刷入的是当年系统（KingRoot 在位=root 可用）；刷后可再走京东阅读 App 的 OTA 升回 2020 固件
   - 注意：线刷有变砖风险，务必按 MfgTool 包内说明操作

2. **官方 update.upx 固件重刷**（350MB 已在 PC：`C:\Users\Cwl\Downloads\05a94f54b9907b4f68ec7e1d4e2f3a7e.upx`）
   - 官方流程：改名为 update.upx 放 /sdcard 根目录 → 京东阅读 App 弹「是否立即执行」→ 确认
   - 已实测：弹窗正常（检测通过），但「立即执行」静默失败——**更新器 com.onyx.android.update 被 disabled 且无法用 shell 启用**（#6）
   - 解法：若通过任意途径拿到一次 root（哪怕临时），第一件事就是 `pm enable com.onyx.android.update`，然后官方流程即可走通
   - 或者：解密 .upx 后自行构造可被 recovery 接受的包（需 #4 的触达问题先解决，故仍依赖线刷或root）

3. **.upx 解密研究**：GitHub `Hagb/decryptBooxUpdateUpx`（含 110 机型密钥表，**无 JDRead1**）；密钥在 OTA 服务 App 的资源（老式）或 libota_jni.so（新式）；本机 OTA App = /system/priv-app/apkupdate-release.apk（已备份 PC），其 dex/resources 中未发现密钥串；若高人可从该 APK 逆向出密钥，解密后可分析固件构造

## 五、备份资产（已 100% 备份，重刷无忧）

- `D:\jdread\backup-pre-reflash-20261001\`：/sdcard 全量 tar（140MB，含书籍/阅读位置/.gdos 设置/字体/KingUser 备份）、ElderHome 装机 APK（346KB，含全部 P16–P49 成果）、root 脚本原件、禁用包清单、系统状态转储
- `D:\jdread\backups\kingroot-teardown\`：KingUser 拆弹备份（原版全套）
- 设备侧：/sdcard/kr-backup/、/data/local/tmp/（klv3/krpatch/ksu.hex 等工具）
- 唯一无法备份：WiFi 密码（重刷后需重输）


---

## 【2026-10-01 晚·重大进展】博阅 T65 线刷包确认同族（用户找到关键文档）

用户提供《T65 软件升级说明书》PDF（博阅 boyue 官方，3 页）+ 两篇百度文库文章链接，证实：

**JDRead1 的 ODM = 博阅（Boyue），T65 与 JDRead1 同族同板族**：
- 同款 MfgTool2 工具包结构（Profiles/Utils/cfg.ini/MfgTool2.exe/MfgToolLib.dll/UICfg.ini）
- 同款**升级孔**：「USB 接口和 TF 卡口之间的小孔」（与 exkulo 教程的刷机孔位置一致）
- 同款进入方式：关机 → 按住升级孔 → 插 USB → MfgTool 状态变 **HID-compliant device** → Start
- 若自动开机：长按电源 10 秒强制关机再试

**T65 线刷流程（PDF 摘录）**：
1. 打开 MfgTool2.exe
2. 关机按升级孔插 USB，等 No Device Connected → HID-compliant device
3. 点 Start（中途卡顿属正常；蓝色进度=升级中；绿色=成功；红色=失败拔线重试）
4. 弹「格式化磁盘 H:」窗口点取消/红叉
5. Stop → Exit

**同板校验清单（刷前必做）**：
- ucl2.xml 的分区表 vs 本机布局（p1=8M/p2=8M/p3=1K/p4=5.7G=data/p5=1G=system/p6=512M=cache/p7=8M=device/p8=8M/p9=16M=vendor，eMMC SanDisk 8GTF4R，SoC=i.MX6 SoloLite「Onyx i.MX 6SoloLite」）
- u-boot.imx 内的板级字符串（MX6SL/JDRead/Venus/T65）
- DDR 初始化参数是否兼容（不同内存颗粒可能不启动——这是唯一可能变砖的环节）

**刷后预期**：T65 包刷入=博阅系统（非京东系统）；root 状态取决于包本身（博阅精简包常带 adb/ root，需实测）；ElderHome（数据应用）与 /sdcard 备份可恢复；京东阅读 App 不再存在（本就是去京东化方向）；触摸屏恢复可用（重刷重置了触禁，需重新处理）。

**包获取渠道**：
- 知乎《博阅T65A 刷精简系统教程》zhuanlan.zhihu.com/p/348582398（需登录浏览器打开）：联系博阅客服/群文件
- 用户已找到的两篇百度文库文章（有文库权限可下载，内含包获取方式）
- B站 BV1pe411W7a6 博阅 likebook 刷机教程视频
- NXP 开源 MfgTool 本体：github.com/nxp-imx/mfgtools

**EPD 波形风险**：PDF 特别提示波形文件需匹配屏批次——T65 包刷 JDRead1 若屏不同批次可能出现显示发灰/残影，实测后如有问题可尝试用 JDRead1 的 update.upx（已备份）中的波形替换（需先解密 .upx——密钥提取见前文）。
