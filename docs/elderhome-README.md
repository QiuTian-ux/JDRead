# 极简桌面（ElderHome）· 构建与使用说明

日期：2026-09-28　目标设备：JDRead（Android 4.4.2 / API 19）

## 一句话
这是一个**按键可导航**的桌面：5 个固定入口（阅读 / 文件管理 / 设置 / WiFi / 系统桌面），
方向键移动焦点，确定键进入；焦点用粗黑边框标识（电纸屏上不靠颜色渐变）。

## 实测结果（adb 注入按键验证，已通过）
| 步骤 | 结果 |
| --- | --- |
| 安装 | `adb install -r` → Success（落在 /data/app，可随时卸载，不动系统分区） |
| 启动 | `am start -n com.jdread.elderhome/.HomeActivity` → 正常显示 |
| DPAD_DOWN | 截图 md5 变化 → 焦点从「阅读」移到下一项 |
| DPAD_RIGHT | 截图 md5 变化 → 焦点移到「WiFi」 |
| DPAD_CENTER | 前台变成 `com.android.settings/.Settings$WifiSettingsActivity` → 入口真的被激活 |

截图：`D:\jdread\shots\eh_1_idle.png`（初始）、`eh_2_down.png`、`eh_3_right.png`（WiFi 带粗黑焦点框）、`eh_4_enter.png`（已进入 WiFi 设置）

## 工程结构
```
D:\jdread\ElderHome\
├─ AndroidManifest.xml          # MAIN + HOME + LAUNCHER，minSdk/targetSdk 19
├─ build.bat                    # 一键构建（aapt → javac → dx → 打包 → zipalign → 签名）
├─ src\com\jdread\elderhome\
│   ├─ HomeActivity.java        # 5 大按钮、防抖、吞返回键、无转场动画
│   └─ Intents.java             # 入口 Intent（显式组件 + 按包名兜底解析）
├─ res\layout\activity_home.xml # 2×2 大按钮 + 底部一行，无 ScrollView
├─ res\values\styles.xml        # 纯白底、无标题栏、windowAnimationStyle=@null
├─ res\values\strings.xml
├─ res\drawable\btn_bg.xml      # 状态选择器
├─ res\drawable\btn_normal.xml  # 常态：1dp 灰边框
├─ res\drawable\btn_focused.xml # 焦点：6dp 黑边框（电纸屏上极醒目）
└─ out\elderhome-signed.apk     # 构建产物（10.5 KB）
```

## 构建环境（已在本机装好，免安装版）
```
D:\jdread\tools\jdk8\jdk                                  # Zulu OpenJDK 8u402
D:\jdread\tools\sdk\build-tools\19.1.0                    # aapt / dx / zipalign
D:\jdread\tools\sdk\platforms\android-19\android.jar
D:\jdread\tools\sdk\tools\lib\find_java.bat               # dx.bat 需要的 java 定位脚本（自建）
```
> 踩坑：build-tools 单独解压时 `dx.bat` 找不到 `tools/lib/find_java.bat`，会**静默什么都不做**；
> 另外 cmd 里调用 `dx.bat` 必须用 `call`，否则父脚本会在 dx 之后直接结束 →
> 这两个坑 build.bat 里都已经处理好了。

重新构建：双击 `D:\jdread\ElderHome\build.bat`

## 安装 / 切换默认桌面 / 回滚
```bash
# 试装（已完成）
adb install -r D:\jdread\ElderHome\out\elderhome-signed.apk

# 手动启动（不切默认也能看效果）
adb shell "am start -n com.jdread.elderhome/.HomeActivity"

# 【键盘确认可用后】再切换默认桌面：停用旧桌面（APK 不删，可逆）
adb shell "su -c 'pm disable cn.modificator.launcher'"
# 或者走 HOME 选择框选“始终”
adb shell "am start -a android.intent.action.MAIN -c android.intent.category.HOME"

# 回滚到旧桌面
adb shell "su -c 'pm enable cn.modificator.launcher'"
adb shell "am start -n cn.modificator.launcher/.Launcher"
adb uninstall com.jdread.elderhome
```

> ⚠️ 顺序很重要：**先确认键盘能回连、WASD 能走焦点，再停用旧桌面**。
> 因为触摸已禁用，如果新桌面出问题又没有键盘，设备就没有输入方式了（只能靠 adb 救回）。

## 与键盘的关系
- 键盘的 WASD → DPAD_UP/LEFT/DOWN/RIGHT 映射已装（`/system/usr/keylayout/Vendor_04e8_Product_7021.kl`），
  所以 WASD 在本桌面里就是上下左右，回车/空格 = 确定。
- 键盘当前处于未连接状态，需要把键盘开机（或按任意键）让它回连主机后再实测。

## 各 App 的按键支持现状
| App | 按键是否可用 | 备注 |
| --- | --- | --- |
| 极简桌面（本工程） | ✅ | 方向键 + 确定键，实测通过 |
| 系统设置 Settings | ✅ | DPAD 高亮正常 |
| 京东读书 com.onyx.jdread | ✅ | 书架/弹窗里 DPAD_CENTER 有效 |
| 文件管理器 Root Explorer | 待测 | 列表界面通常支持 DPAD |
| Via 浏览器 | 待测 | 网页内无法用方向键，需要触摸或鼠标 |

---

## 2026-09-28 更新：已切换为「只用极简桌面」

- 执行：pm disable cn.modificator.launcher（旧桌面 APK 与数据都保留，未删除）
- 结果：按 HOME 键后桌面立即变为 com.jdread.elderhome；**重启后依然是它**（mHomeProcess = com.jdread.elderhome）
- 当前禁用包：cn.modificator.launcher、com.shere.assistivetouch、com.android.soundrecorder、com.onyx.android.update、com.kadbbz.smartcleaner
- 触摸仍禁用（/dev/input/event1 = c---------）；root 正常

### 备份清单（切换前已做，md5 双端一致）
`
E-Ink-Launcher-0.1.8.3.apk           310049 B  md5 64480cddea36ebf6e6f3f274763a50bd  （设备 /system/app 同名文件同 md5）
data\cn.modificator.launcher.tar.gz      445 B  （含 shared_prefs/launcherPropertyFile.xml，即它的入口配置）
state-before.txt                                  （切换前状态快照）
`

### 回滚到旧桌面（两条命令）
`ash
adb shell "su -c 'pm enable cn.modificator.launcher'"
adb reboot
`

### 注意
旧桌面被停用后，它的内置 FTP 传书功能也随之停用；传书改走下面三种之一：
1. USB MTP（插线即可，系统自带，无需改动）
2. 极简桌面后续版本内置「传书」入口（busybox 已自带 ftpd/httpd/tcpsvd，可一键在 WiFi 上开个 FTP，PC 端用资源管理器拖书）
3. 我这边用 adb push 直接送书到 /sdcard
