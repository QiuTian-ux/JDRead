# 05 · root 恢复尝试与固件重刷交接（GLM/ZCode，2026-10-01）

> 面向：接手 JDRead 项目的 AI / 用户本人。
> 背景：为断 KingRoot 后台复活链（省电），GLM 锁死了 KingUser 主程序与引导件 → root 全断（su 授权 32s 超时拒绝）。
> 本文 = 全部尝试记录 + 完整备份清单 + 重刷流程 + 刷后恢复 runbook。
> 详细技术记录另见：`C:\Users\Cwl\.zcode\cli\memories\projects\default-1f5f7aee4251500b\memory\jdread-root-restore.md` 与 `D:\jdread\backup-pre-reflash-20261001\`。

---

## 1. root 断因（一句话版）

KingUser.apk（000 + immutable）与 applib 六引导件（kd/ktools/iscan/krdem/tools/tm.dex，000+i）被锁死 →
ku.sud（setuid su）授权时连不上 KingUser UI（32s 超时拒绝）→ 解锁需要 root → 死锁。

**注意（WB P20 结论修正后仍然成立的部分）**：KingUser 常驻守护链（kr_guard/.krsh/ktools）已被永久拆除
（install-recovery.sh 里的 v1/v2 清场块 + 启动行管控），省电目标本身已达成；断的只是 su 授权链。

## 2. 已穷尽的通道（全部失败，别重试）

| 通道 | 结论 |
| --- | --- |
| dirtycow CVE-2016-5195 | 内核 3.0.35（2020-12 构建）已修补；多目标/多轮竞写零命中（自编静态 ARM racer） |
| CVE-2013-6282 put_user/get_user | 已修补：setsockopt 传内核地址 = EFAULT（对照：用户地址读取正常） |
| CVE-2014-3153 futex | 同批安全回移，几乎必然已修补，未浪费时间验证 |
| recovery 手动/自动刷包 | 三重死：墨水屏永不刷出菜单（永远白屏）、recovery 无 adbd、/cache 0770 不可写 |
| 重装 KingUser | 原版=UID_CHANGED（孤儿数据目录+uid 10003 被 setting 占用）；改版本号=必破签名 |
| push_to_system | 4.4 的 ctl.start 不传参，$1 恒空 |
| krperm.txt 后门 | 7 种内容（含真实重启）全无效；字符串在 ku.sud 中无任何指针/字面量引用（池+MOVW/MOVT 扫描均无），解析函数未能定位 |
| fb_mem（kernelchopper） | i.MX6 fb0 驱动校验 mmap offset（EINVAL） |
| 其他 | sshd/dropbear 不存在；/data/rftesttool 不存在；kallsyms 全零；无 debuggable 包可 run-as；gdosd 命令解析是固定 case 无注入 |

**已验证无损害**：sqlite3 等测试目标完好（早期"成功"是匹配脚本误报）；ElderHome 与预装文件未变。

## 3. 备份清单（已完成，`D:\jdread\backup-pre-reflash-20261001\`）

| 文件 | 内容 |
| --- | --- |
| `sdcard-full.tar`（140MB） | **/sdcard 全量**：Books 全部书籍、`.gdos/`（settings.json/library.json/books.db/cache/fonts/sleep）、kr-backup（KingUser 备份）、全部截图证据、apkupdate-release.apk 备份 |
| `elderhome-installed.apk`（346KB） | 当前装机版 ElderHome（来自 /data/app/com.jdread.elderhome-1.apk，含 WB 全部 P16–P49 成果） |
| `dtmp-klv3` | 修正版 keylayout（**key 30 → DPAD_LEFT**，修 A 键；原 v2 把 A 误映射成 CTRL_LEFT） |
| `system-etc-gdosd.sh` / `system-etc-install-recovery.sh` / `system-etc-keybridge.sh` | root 脚本原件（重刷会恢复出厂，需照这些重装） |
| `packages-system/-disabled/-3rd.txt` | 系统包/禁用列表/三方包清单（重刷后照 disabled 列表恢复禁用） |
| `getprop-all.txt` / `build.prop` / `mounts.txt` / `cpuinfo.txt` / `settings-system-keys.txt` | 系统状态（息屏 600000、自动关机 0、自动全刷键值 8 等） |
| `list-system-app/-xbin/-kingroot-applib.txt` | 关键目录清单 |
| `dtmp-*` | /data/local/tmp 遗留物（krpatch/ksu.hex/krui.jar 等，重刷后自然消失，PC 有存档） |
| PC 另有 | `D:\jdread\backups\kingroot-teardown\`（KingUser 原件全套+testkey 对+ksu.hex）；`cve\kdump.bin`（18.9MB 内核镜像转储）；`cve\rootfix-signed.zip`（testkey 签名的解锁 OTA，**注意：本机 recovery 校验的是京东自己的 dev 证书，不是 AOSP testkey**） |

**会丢失、需要用户自己记的**：WiFi 密码（/data/wifi 配置无法无 root 备份）。

## 4. 固件包获取渠道（社区现状）

- 官方直链没有公开；社区流转在 **闲鱼（搜 JDRead 固件）、百度网盘转存、什么值得买该帖评论区、京东客服**。
- 固件版本对准：`JDR6.C1.202012160210`（fingerprint `Onyx/JDRead/JDRead:4.4.2/.../1561:user/dev-keys`）。
- 另有社区"刷回原生安卓"路线（smzdm `post.smzdm.com/p/a25gd3dp/`）——注意那是**换掉京东系统**，与本恢复流程方向不同，二选一。
- B 站 root 教程（BV1fd4y1D76H）是"KingRoot PC 重新 root"路线：KingRoot 服务器已死，2026 年成功率未知，但设备开发者模式已开、USB 调试已开，成本低可以顺手试。

## 5. 刷后恢复 runbook（重刷完成、系统起来之后，按顺序）

前提：重刷恢复出厂自带 KingRoot 5.3.6（root 可用，`su -c` 直接能用）；触摸屏恢复可用（触禁脚本被重置）。

1. **重新禁触摸**（照 `system-etc-install-recovery.sh` 里的 DSH 块，用 su 追加回 install-recovery.sh + 手动 chmod 000 /dev/input/event1 立即生效）；
2. `adb install elderhome-installed.apk`；
3. 恢复 /sdcard：`busybox tar -xf sdcard-full.tar -C /`（或 adb push tar 后解；至少恢复 `/sdcard/.gdos/`、`/sdcard/Books/`）；
4. 恢复禁用列表：对 `packages-disabled.txt` 里 5 个包逐一 `pm disable-user`；
5. 重装 root 脚本：gdosd.sh / keybridge.sh 放回 /system/etc（用 su cp），install-recovery.sh 按备份追加 gdosd/keybridge 启动块（触摸块第 1 步已含）；
6. 修 keylayout：`su -c "cp /data/local/tmp/klv3 /system/usr/keylayout/Vendor_04e8_Product_7021.kl"`（A 键修复，或直接用备份 dtmp-klv3）；
7. 删 preBooksConfig：`su -c "rm /system/media/prebooks/preBooksConfig*"`；
8. WiFi 重连（密码要重输）；
9. 重启 → 五键回归 + 抽查书籍打开/阅读位置。

## 6. 给接手 AI 的三句话

1. root 在重刷前**不要**再尝试任何 exploit——内核是 2020 年打了补丁的（dirtycow/6282 实测均 EFAULT/无效），别浪费时间；
2. root 恢复后，**别再动 KingUser 的文件权限**——省电清场用 install-recovery.sh 的 v1/v2 清场块就够了（它们不碰权限，只 force-stop + pkill）；
3. 本文 + `backup-pre-reflash-20261001\` + 记忆文件 jdread-root-restore.md 三处合起来才是完整交接。

---

## 7. 【新增·重要】刷机/擦除 /data 之后，root 可以自己拿回来（不需要原版 KingRoot）

DSH 在 2026-10-01 把 su 的授权链彻底搞清了（详见 `分析/分析-阶段51-su授权协议与root路线.md`）：

- `su`（setuid root，完好的）授权时做三件事：① 在 `/dev/kinguser.req.cache/` 建一个 **600、属主=KingUser 应用 uid** 的 socket；
  ② 广播显式组件 `com.kingroot.kinguser/.receiver.SuRequestReceiver`；③ 等对方连 socket 回一句 `ALLOW`。
- 现在断链的**唯一原因**：原版 KingUser 应用坏了（APK 被 chmod 000）且**装不回去**——
  `/data/data/com.kingroot.kinguser`（uid **10003**）这个幽灵目录还在，同包名安装必报 `INSTALL_FAILED_UID_CHANGED`；
  而删它需要 root（它的父目录 `/data/data` 是 771 system）。su 要的正是 uid 10003 → 死循环。
- **但 `/data` 一旦被格式化**（刷机、或 MfgTool 只擦 data 分区），这个目录就没了 → 包名空出来 →
  装**我们自己写的替身**（包名就叫 `com.kingroot.kinguser`）→ 它会拿到一个新 uid →
  su 会按这个新 uid 建授权 socket → **替身能连上并回 `ALLOW` → su 放行 → root 回来**。

**替身已经做好并构建过**：
```
D:\jdread\ku-kinguser\out\kinguser-standin-signed.apk   （8.7KB，包名 com.kingroot.kinguser）
源码：D:\jdread\ku-kinguser\  （含 SuRequestReceiver 应答器 + 常驻服务 + 运行时 receiver 双保险）
```
**刷后操作**（写进 runbook）：
```powershell
adb install -r D:\jdread\ku-kinguser\out\kinguser-standin-signed.apk
adb shell am start -n com.kingroot.kinguser/com.kingroot.kinguser.activitys.SuNotifyActivity   # 注册应答器
adb shell "su -c id"          # 预期：uid=0(root) gid=0(root)
```
> 前提：刷完之后的系统里 **`/system/xbin/ku.sud` 还在**（T65/博阅整包刷入可能不带它 → 那就用博阅系统自带的 root 方案，
> 或者把原系统的 `ku.sud` 备份推回去；备份位置见 `06` 的资产清单）。
