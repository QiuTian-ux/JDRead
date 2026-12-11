# JDRead 按键通路实测报告（用 adb 模拟键盘，等于给蓝牙键盘做预演）

日期：2026-09-28　设备：JDRead（Android 4.4.2）
方法：触摸屏已在设备节点层禁用（/dev/input/event1 = `c---------`），改用 `adb shell input keyevent <code>` 注入按键，逐次 `screencap` 比对。

## 一、结论速览

| 场景 | 注入按键 | 结果 | 判定 |
| --- | --- | --- | --- |
| 桌面 E-Ink Launcher | TAB(61) / DPAD_RIGHT(22) / DPAD_DOWN(20) | 4 张截图 md5 全部相同（`119454ff5a2c94646e9a81daf26a441a`） | ❌ 完全无响应 |
| 桌面 E-Ink Launcher | DPAD_CENTER(23) / PAGE_DOWN(93) / DPAD_LEFT(21) / ENTER(66) | 截图仍为同一个 md5，未启动任何应用 | ❌ 无法选择 |
| 系统设置 Settings | DPAD_DOWN ×2 | "更多..." 出现高亮焦点（settings_1.png） | ✅ 原生支持方向键 |
| 京东读书 弹窗 | DPAD_CENTER | 勾选了"以后不再提醒"复选框（rd_c_center.png） | ✅ 阅读器认 DPAD/ENTER |
| 京东读书 弹窗 | DPAD_DOWN / TAB / BACK | 焦点卡在复选框上，"知道了"点不到，弹窗关不掉 | ⚠️ 有坑（见三） |

**一句话**：系统和阅读器都能用键盘/控制器操作，唯一不支持按键的就是现在这个桌面。

## 二、可直接复用的命令

```bash
# 注入按键（= 键盘/控制器的等效操作）
adb shell "input keyevent 20"     # DPAD_DOWN
adb shell "input keyevent 22"     # DPAD_RIGHT
adb shell "input keyevent 23"     # DPAD_CENTER（确定）
adb shell "input keyevent 66"     # ENTER
adb shell "input keyevent 61"     # TAB
adb shell "input keyevent 4"      # BACK
adb shell "input keyevent 93"     # PAGE_DOWN
adb shell "input keyevent 92"     # PAGE_UP
adb shell "input keyevent 224"    # WAKEUP（只唤醒，不会误关屏）

# 截图取证
adb shell "screencap -p /sdcard/x.png" && adb pull /sdcard/x.png D:\jdread\shots\x.png

# 关键发现：input tap 走 InputManager 注入，不受触摸设备节点被禁用影响
adb shell "input tap 732 1072"    # 例如：点掉阅读器云盘弹窗的"知道了"
```

## 三、两个重要副产品

1. **触摸禁用后仍能精确点击**：`input tap` 不经过 `/dev/input/event1`，所以触屏就算被 chmod 000，adb 侧依旧能点。日常救急（关弹窗、点按钮）够用；但用户自己按不了，只能靠我们远程。
2. **阅读器"云盘通知"弹窗是键盘盲区**：方向键只能落在"以后不再提醒"复选框上，"知道了"按钮不可达，TAB/BACK 也无效——最后是用 `input tap 732 1072` 关掉的。以后遇到同类弹窗，用 tap 收尾即可。

## 四、蓝牙键盘接入（现在就能做）

- 蓝牙开关状态：`settings get global bluetooth_on` = **1（已开启）**
- 配对路径（触摸已禁用，二选一）：
  - **A（最省事）**：临时放开触摸 `adb shell "su -c 'chmod 660 /dev/input/event1'"` → 正常配对 → 配完 `chmod 000`（重启也会被启动脚本自动禁用）
  - **B**：全程用 adb 的 `input keyevent` 把设置导航到"蓝牙"页面，选设备配对；配对码在键盘上敲 + Enter（BT 键盘在配对过程中本身就能输入）
- 配对完成后确认键位：
  ```bash
  adb shell "getevent -pl"   # 找到新设备，看它上报哪些 key
  adb shell "getevent -lt"   # 边按边看
  ```
- 键盘一般走 `Generic.kl`，方向键 / Enter / PageUp / PageDown 天然可用，**基本不需要改 keylayout**；只有特殊按键（多媒体键、厂商键）才需要给 `Vendor_XXXX_Product_YYYY.kl` 加映射。

## 五、下一步

1. 桌面必须换成**按键可导航**的版本 → 独立极简桌面（5 个 focusable 大按钮 + 高对比焦点框），这也是唯一需要"写代码"的地方。
2. 构建前置：PC 需装 JDK 8 + Android SDK build-tools 19.1（aapt / dx / zipalign）。装好后：编译 → 自签 → `adb install` 试装 → 用 `input keyevent` 验证焦点 → `pm disable cn.modificator.launcher` 切过去（随时 `pm enable` 回来）。
3. 控制器到货后流程完全一致（DPAD + ENTER 是通用语言），键盘先行验证不吃亏。

## 六、截图索引（D:\jdread\shots\）

```
home_0.png          桌面基线（10 宫格）
keys_tab/dpad/center.png  注入按键后，三张 md5 完全相同 → 桌面无响应
settings_0/1.png    设置页 DPAD_DOWN 前后（1 里"更多..."高亮）
reader_1.png        阅读器书架 + 云盘弹窗
rd_c_center.png     弹窗里 DPAD_CENTER 勾上了复选框
rd_i_tap.png        用 input tap 关掉弹窗后的干净书架
```
