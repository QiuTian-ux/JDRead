# JDRead 电纸书改造工程

把一台只能看京东阅读的 6 寸电纸书，改造成 **开机进自家桌面、只用几个键就能读完一本书** 的机器。
本仓库是这条链路上的**源码**与**经验总结**（97 篇交接/阶段分析 + 踩坑记录），不含厂商固件、反编译产物与设备转储。

---

## 一、设备与硬约束

| 项 | 实况 |
|---|---|
| 系统 | Android 4.4（API 19），厂商定制 ROM |
| 屏幕 | 6 寸电纸屏，300 ppi，**只适合白底黑字 + 粗黑焦点框**，禁动画/透明/滚动 |
| 按键 | `gpio-keys` 真实只有 POWER / WAKEUP / FILE 三个键，**没有返回键、没有触屏**（触摸已用 EVIOCGRAB 静默） |
| 外接 | USB / 蓝牙遥控器、WASD 键盘，按键统一翻译成 DPAD |
| 约束 | 厂商限制第三方安装（`INSTALL_FAILED_USER_RESTRICTED`）、无 root 时 su 通道断裂 |

关键判断：**`keylayout` 里声明了哪些键 ≠ 硬件真实存在哪些键**。以 `/proc/bus/input/devices` 的 KEY 位图 + `getevent -pl` 为准（`gpio-keys.kl` 里写了 DPAD/PAGE/HOME/MENU，硬件上全没有）。

---

## 二、交付物

**ElderHome**（`app/ElderHome`，自研 Launcher + 阅读器，45 个 Java 文件，约 2500 行主类）：

- 桌面 / 书架：自绘焦点导航，替代京东桌面
- 阅读器：TXT / EPUB / CBZ，StaticLayout 懒分页（按**字符偏移**记页码，不是页号）、总页数后台预计算
- 排版：首行缩进、段间距、中文两端对齐、标点避让、中英混排 kerning、字体库（可换字重字号）
- 交互：`KeyRouter` 单表路由（物理键 → 语义动作 → 页面 onAction），五键可达全功能
- 附加：HTTP 分享服务器（手机传书进设备）、休眠海报、蓝牙/USB 遥控、Perf 埋点

配套小工程：`app/ku-cafe`、`app/ku-decoy`、`app/ku-kinguser`（su 授权协议探针）、`app/phone-key`（手机当遥控器）。

---

## 三、目录结构

```
app/ElderHome/          自研桌面+阅读器（src / res / gen / AndroidManifest / build 脚本）
app/ku-*/                su 授权协议探针与替身 App
app/phone-key/           手机端遥控 App
docs/                    项目总结、大总结、机器身份卡、按键与 WASD 方案
docs/handover/           交接文档（00 一分钟交接 → 07 验证材料）
docs/handover/analysis/  89 篇阶段分析：从 GDOS 到 P16 预取到排版拉锯复盘
docs/chatter/            过程记录（含失败与返工）
scripts/                 设备侧 shell（按键桥、触摸禁用、开机屏蔽、回滚）
scripts/reverse/         分析脚本（kdump 扫描、密钥扫描、UPX 解密说明）
config/keylayout/        外接键盘/遥控器的 .kl 映射
research/upstream/       AOSP Layout/Paint/StaticLayout 与 FBReader 排版参考（Apache-2.0 / GPL 摘录，仅作对照）
```

---

## 四、构建

`app/ElderHome/build.bat` 走的是**老式无 Gradle 链**（JDK 8 + build-tools 19.1.0）：

1. `aapt package -m -J gen` 生成 R.java
2. `javac -source 1.6 -target 1.6 -bootclasspath android.jar`
3. `dx --dex` 打包 classes.dex（依赖 `zxing-core-3.3.0.jar`，仅用于二维码分享）
4. `aapt package` + `aapt add` + `zipalign` + `jarsigner`

需要自备：JDK 8、`build-tools/19.1.0`（aapt/dx/zipalign）、`platforms/android-19/android.jar`、`libs/zxing-core-3.3.0.jar`。
脚本里的 `D:\jdread\tools` 是本机绝对路径，**换机器必须改**。

> 签名 keystore **未上传**（仓库里不放私钥）。`build.bat` 检测不到 `tools/elderhome.keystore` 时会自动 `keytool -genkeypair` 生成一个，口令 123456，仅供自用装机。

---

## 五、十条最贵的经验

1. **按键只留一处解析**：`keylayout` 只把物理键映射成中性 DPAD/BACK/HOME，含义交给 `KeyRouter` 按场景解释。把 A/D 直接映射成翻页键会让桌面立刻失去左右导航（真实踩过）。
2. **五键逃生铁律**：任何界面、任何子模式（弹窗/标记/字符输入/数值调整）都必须能用现有这几个键走到底并退出。只写"按返回键退出"= 用户被卡死（真实事故：高光标记模式只能强杀进程）。
3. **`StaticLayout.spacingMult` 乘的是字体自带行高**（CJK ≈1.4×字号），要"行距 = 字号 × 倍数"必须换算 `spacingMult = lineSpacing×fontSize/(descent−ascent)`，否则设 1.5 实得 2.1 倍。
4. **`LeadingMarginSpan` / `LineHeightSpan` 是按段落生效的**，做不到"只缩进首行""只在段末留白"。要逐行效果只有两条路：逐字符 `ReplacementSpan`，或绘制阶段自己算。
5. **阅读位置存字符偏移，不存页号**——页号会随字号/行距变化立刻失效。
6. **`pm block` 不需要 root**（写 package-restrictions.xml、重启保持）；但 `android:persistent="true"` 的系统应用即使 `disable-user` 仍会被 AMS 拉起，必须让 PackageManager 扫不到它（移出 `/system/app`）。
7. **无 root 静音触摸**：`open("/dev/input/eventX")` 后 `ioctl(EVIOCGRAB, 1)` 只读丢弃，物理按键不受影响（事件数 1936 → 0）。
8. **su 授权链断裂的取证**：`strings su` 看协议 + `cat /proc/net/unix` 抓它新建的 socket + `stat -c '%a %u %g'` 看权限。本例 `srw------- 600 uid=10003` = 只有原版 App 的 uid 能授权，没有 root 就无法伪造。
9. **`adb install -r` 之前必须 `am force-stop`**，否则报「package not installed?」，看着像崩溃其实是安装竞态。
10. **批量改码脚本一律先写临时文件再原子改名**——本项目曾把 1600 行源码截成 0 字节（脚本还打印了 ok）。

完整清单见 `docs/handover/02-踩坑与责任人.md` 与 `docs/handover/analysis/`。

---

## 六、未上传的内容

| 目录 | 体积 | 原因 |
|---|---|---|
| `tools/` | 1.96 GB | JDK/SDK/apktool/jadx/zig 等工具链，可自行下载 |
| `reverse/` | 1.05 GB | 厂商 APK 反编译的 smali/java（第三方代码，不再分发） |
| `backups/`、`backup-*` | 620 MB | 设备全量备份与固件镜像 |
| `device-tmp/`、`archive/`、`shots/` | 700 MB | 设备侧临时产物与截图 |

需要其中某一项时，从本机 `D:\JDRead` 原地取。

---

## 七、说明

- 全部工作针对**本人持有**的一台设备，目的是让它可用、可维护、可恢复到原厂状态。
- 文档里出现的序列号、MAC、内网地址均属本机资产，**仓库默认 private**。
- AOSP / FBReader 参考源码仅作排版对照，版权归各自项目（Apache-2.0 / GPL），未修改后分发。
