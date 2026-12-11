# JDRead 原生设置功能清单（自研设置中心补齐用 · 对标报告）

> 日期：2026-09-28
> 设备：JDRead 电纸书（Android 4.4.2 / API19 / 1072×1448 墨水屏，root 可用，触屏 `/dev/input/event1` 已永久 chmod 000）
> 材料：`D:\jdread\reverse\JDRead-release.apk`（50,507,423 B，包名 `com.onyx.jdread`，sharedUserId `android.uid.jdread`，minSdk 16 / targetSdk 27）+ 设备框架 `D:\jdread\reverse\framework.jar`
> 反编译产物：`D:\jdread\reverse\settings-survey\`（`src-onyx/` = Onyx libsetting + Onyx SDK，`src-jd/` = JDRead 设置与阅读设置，`src-fw/` = 设备 framework 的 `android.onyx.*`，`apktool-res/` = 资源与 raw 机型 JSON）
> 约束遵守：未使用 adb / 未连接设备；未修改 `D:\jdread\ElderHome` 下任何源码（仅只读查看结构用于对标）

---

## 0. 结论：三条最高价值发现

1. **原生的“设置”本质是写 `Settings.System`，而且框架真的读它。**
   `com.onyx.android.libsetting.util.SystemSettingUtil` 全部走 `Settings.System.putInt/getInt`；设备框架 `framework.jar` 里 `android.onyx.util.PhoneWindowHelper` 直接读 `Settings.System.KEY_MAP_MODE / LONG_PRESS_FEATURE`，`android.onyx.hardware.DeviceController` 读 `wake_up_brightness_key / brightness_state_key`，`android.onyx.services.OnyxDeviceService` 读 `close_wifi_delay`。
   → **只要写对键名，按键映射、确认键长按、唤醒开前光、WiFi 闲置关闭都无需改 framework、也无需重启装改，输入即生效（部分项需 framework 下次读取）。**

2. **“清残影 / 全刷”有一个框架级广播：`refresh_screen`。**
   `PhoneWindowHelper.fullRefreshScreen()` 就是 `sendBroadcast(new Intent("refresh_screen"))`。任何 App、任何界面都能一键全刷，比自绘全刷更安全（我们此前踩过写 `/sys/class/graphics/fb0/blank` 导致显示异常，本方案不碰该节点）。
   另有框架级**按压次数自动全刷**：`Settings.System.auto_refresh_press_times`（默认 5，`ViewUpdateHelper.applyGCOnce()`），对非系统 App 前台生效。

3. **原生的“按键自定义”最完整的一层是 `left_short/left_long/right_short/right_long` 四个字符串键**（动作名，见 §6.2），但仅当 `DeviceConfig.custom_key_mapping` 为真时框架才启用；否则框架只按 `key_map_mode`(1~8) + `long_press_feature`(1/2) 这套粗粒度映射走。另有 `switch_key` 可把翻页键换成音量键语义。

补充（任务书已过时的一点）：**自研 `ElderHome` 源码树里已经有蓝牙页**（`BluetoothPage.java`，已在 `HomeActivity.buildNetHub()` 的 `P_BLUETOOTH` 分支挂上，`网络 → WiFi / 蓝牙 / 网络传书`）。所以“蓝牙待补”不再成立，剩余缺口见 §4。

---

## 1. 调研方法与证据等级

| 项 | 做法 |
| --- | --- |
| 资源/文案 | `apktool 2.9.3 d -s`（只解资源，不反编译代码）→ `res/xml/*.xml`（原生 PreferenceScreen 原文）、`res/values*/strings.xml`、`arrays.xml`、`raw/*.json` |
| 代码 | 只对 3 个 dex 做 jadx 反编译（不动 50 MB 全包）：`classes2.dex`（Onyx libsetting + Onyx SDK，6863 类）、`classes3.dex`（JDRead 设置/阅读设置，8336 类）、`framework.jar!classes.dex`（设备框架，8.9 MB） |
| 定位方法 | 先用字符串扫描列出类描述符并做“类 → 定义它的 dex”映射（解析 dex `class_defs`），只反编译相关 dex，规避全量反编译 |
| 证据等级 | **A**＝资源明文/机型 JSON 原文；**B**＝类名+键名+方法体；**C**＝框架行为由代码推断 |

复现命令见 §6.6。

---

## 2. 原生设置一共三套 UI、三层持久化

### 2.1 三套 UI

| UI | 入口类 | 分组（官方文案，取自 zh-rCN） | 适用 |
| --- | --- | --- | --- |
| ① Onyx 系统设置（网格图标页） | `com.onyx.android.libsetting.view.activity.DeviceMainSettingActivity`（12 栏 RecyclerView + OTA 按钮 + 清理测试 App 按钮 + 头部机型信息） | `setting_network` 网络连接 / `setting_user_setting` 用户设置 / `setting_power` 电源管理 / `setting_lang_input` 语言和输入法 / `setting_date_time` 日期与时间 / `setting_application` 应用管理 / `setting_storage` 存储 / `setting_security` 安全隐私 / `setting_error_report` 错误收集 / `setting_production_test` 生产测试（另可配 `setting_wifi` WiFi、`setting_bluetooth` 蓝牙、`setting_ota` 固件更新、`setting_product_detail` 产品规格、`setting_item_device_info`） | 系统级，跟机器走 |
| ② JDRead App 设置 | `com.onyx.jdread.setting.ui.SettingFragment`（`setting_content` 数组 + `setting_drawables`） | 一级：`wireless_network` 无线网络 / `intensity_control` 亮度调节 / `page_refresh` 翻页刷新 / `interest_rates_screen_time` 熄屏时间 / `laboratory` 孵化器 / `help_and_feedback` 帮助与反馈<br>设备设置（`device_configs`）：`hour_format` 时间格式 / `bluetooth_setting` 蓝牙设置 / `screen_saver` 屏幕设置 / `password_setting` 密码设置 / `read_setting` 阅读设置 / `device_information` 设备信息 / `system_update` 系统更新 | 京东定制，是用户实际看到的“设置” |
| ③ 阅读器内设置 | `com.onyx.jdread.reader.menu.dialog.ReaderSettingMenuDialog` + `ReaderSettingMenuDialogHandler`（18 个 handler）+ `ReaderConfig` | 字号 / 字体 / 行距 / 段距 / 上下边距 / 左右边距 / 翻页区域 / 横竖屏 / 对比度 / 简繁转换 等 | 阅读中调排版 |

### 2.2 三层持久化

| 层 | 载体 | 写入者 | 例子 |
| --- | --- | --- | --- |
| L1 系统设置库 | `Settings.System`（`settings get/put system <key>`） | `SystemSettingUtil.changeSystemConfigIntegerValue()`、`PowerUtil`、`KeyBindingSettingUtil`、框架自身 | `key_map_mode`、`long_press_feature`、`screen_off_timeout`、`auto_poweroff_timeout`、`close_wifi_delay`、`wake_up_brightness_key`、`screen_brightness`、`brightness_state_key`、`auto_refresh_press_times`、`switch_key`、`left_short/left_long/right_short/right_long` |
| L2 App 私有 SharedPreferences | `JDPreferenceManager`（`com.onyx.jd.sdk.utils.JDPreferenceManager`） | JDRead 设置页/阅读器 | `refresh_rate`(默认 40)、`reader_page_turn`、`Display page number`、`Display time`、`Cloud storage`、`library_display_progress`、`auto_open_light`、`is_go_back`、`edit_origin_text_key`、`screen_saver_key`、`download_version`、`is_force_outage`、`cache_ad_info`、`show_read_setting_guide_right` |
| L3 机型/能力配置 JSON | `res/raw/settings_*.json`（`SettingConfig`）、`res/raw/jdread*.json`（`JDDeviceConfig`）、框架 `DeviceConfig`（读 framework-res 的 raw） | 出厂固件 | `settings_pl107.json`、`settings_edu.json`、`settings_onyx.json`、`settings_onyx_imx6_kit_kat.json`、`settings_debug.json`；`jdread.json`(JDRead-1) / `jdread2.json`(JDRead-2) / `jdnote.json` |

### 2.3 机型 JSON 决定“有没有这一项”（重要）

`SettingConfig` 按 `Build.MODEL` → 硬件族（`onyx_imx6_kit_kat` / `onyx_rk3026` / `onyx_rk32xx`）→ `onyx` 兜底 顺序合并 JSON：

```json
// settings_pl107.json（本机最可能的机型配置，字段名原样）
{ "has_front_light": false, "hide_vpn_setting": true, "hide_drm_setting": true,
  "use_edu_config": true, "custom_row_count": 2,
  "setting_item_list": ["setting_item_wifi","setting_item_bluetooth","setting_item_power",
      "setting_item_product_detail","setting_item_firmware_update",
      "setting_item_production_test","setting_item_error_report"],
  "test_apps": ["com.onyx.test","com.onyx.android.production.test","com.onyx.android.screenmanager"] }
```

```json
// settings_onyx.json（前光/超时可选值都在这里定义）
{ "has_front_light": true, "system_wake_up_front_light_key": "wake_up_brightness",
  "system_screen_off_key": "screen_off_timeout", "system_power_off_key": "auto_poweroff_timeout",
  "enable_key_binding_key": false,
  "power_off_timeout_values": [900000,1800000,3600000,-1],
  "screen_screen_off_values": [60000,300000,600000,1800000,-1],
  "network_inactivity_timeout_values": [300000,600000,900000,1800000,2700000,3600000,-1] }
```

```json
// settings_onyx_imx6_kit_kat.json
{ "system_wifi_inactivity_key": "close_wifi_delay",
  "screen_screen_off_values": [60000,300000,600000,1800000],
  "power_off_timeout_values": [900000,1800000,3600000,43200000,86400000,-1] }
```

```json
// settings_debug.json —— 打开“按键映射”页的开关就是它
{ "enable_key_binding_key": true }
```

```json
// jdread.json（JDRead-1 能力表）
{ "supportScribble": false, "readerFunctionBarRow": 1, "readerFunctionBarCol": 3, "supportSoftBack": true,
  "systemUpgradesRemainStorage": 800, "systemUpgradesRemainStorageInstall": 550, "normalRemainStorage": 100,
  "defaultFolder": ["Books","Notes","Log"], "deviceModel": "JDRead-1", "deviceSettingIconName": "ic_setting_jdread",
  "supportHardBack": false, "showSwitchLibrary": true, "autoOpenLight": true,
  "versionPrefix": "JDR6.C1.", "copyrightFileName": "copyright_notice.html", "vipNoticeFileName": "jdread_vip.html" }
```

> 结论：`key_binding_key`（按键映射）与 `dpad_center_long_press_title`（确认键长按）两项的显示条件（`ApplicationSettingActivity.b()` 原文）：
> ```java
> if (!this.h.isEnableKeyBinding()) { this.f.setVisible(false); this.g.setVisible(false); return; }
> this.f.setEntryValues(... hasTouch(ctx) ? long_short_click_key_map_mode_value : ..._for_tp_model);
> this.f.setEntries(... hasTouch(ctx) ? long_short_click_key_map_summary : ..._for_tp_model);
> this.g.setVisible(!DeviceFeatureUtil.hasTouch(getContext()));   // 有触屏就不显示“确认键长按功能”
> ```
> 即：① 两项都要 `enable_key_binding_key=true`（`settings_debug.json`）才可见；② “确认键长按功能”**在带触摸屏的机型上直接隐藏**——本机硬件有触屏（只是被我们 chmod 掉了），所以原生设置里很可能看不到它，但**键 `long_press_feature` 依然是框架读的**。
> → 我们要抄这两项，**不必依赖该 JSON，直接写 L1 的两个键即可**（框架只看键值，不看这个可见性开关）。

---

## 3. 原生设置功能清单（按官方分组）

> 取值/选项均为资源原文；键名为**真实可写的键**（`android:key="@string/xxx_key"` 的值就等于该 string 资源名，已核对 `values/strings.xml` 实际字符串）。

### 3.1 网络

| 名称（中文） | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 无线网络（JD 一级项） | 进 WiFi 页 | — | `SettingDataModel` → `WireLessEvent` → `WifiFragment`（A/B） |
| WiFi（Onyx 开关项） | 开关 WiFi | 开/关 | `wifi_setting_key`（E4）；`com.onyx.android.libsetting.view.activity.WifiSettingActivity`（`OnyxCustomSwitchPreference`） |
| WiFi 列表 / 连接 / 忘记 | 扫描、连接、忘记网络 | 行状态文案取自 `wifi_status`/`wifi_status_with_ssid`/`wifi_signal`；安全类型 `wifi_access_security`（`security_none/wep/psk`）与新增网络 `wifi_add_access_point_security`（None/WEP/WPA/WPA2 PSK → 0/1/2） | `com.onyx.android.sdk.wifi.WifiAdmin`（`triggerWifiScan/connectWifi/createWifiConfiguration/forget/getSecurityString/getWifiSignalLevel/getLocalIPAddress`）（A/B） |
| 静态 IP / 网关 / 掩码 / DNS | 手动网络参数 | 开关 + 5 个值 | 框架 `Settings.System`：`wifi_use_static_ip`、`wifi_static_ip`、`wifi_static_gateway`、`wifi_static_netmask`、`wifi_static_dns1`、`wifi_static_dns2`（B，`android/provider/Settings.java`） |
| 蓝牙（Onyx 开关项） | 开关蓝牙 | 开/关 | `bluetooth_setting_key`（E4）；`com.onyx.android.libsetting.manager.BluetoothAdmin`（`toggleBluetoothEnabled` + 监听 `android.bluetooth.adapter.action.STATE_CHANGED`）；分类 12 → `android.settings.BLUETOOTH_SETTINGS`；`BluetoothSettingActivity` 只是空壳 Activity（B） |
| 蓝牙设置（JD 设备设置项） | 进蓝牙 | — | `bluetooth_setting` → `BluetoothSettingEvent`；`com.onyx.jdread.main.receiver.BluetoothStateChangedReceiver`、`BluetoothStateChangeEvent`（B） |
| VPN | 进 VPN 配置 | — | `vpn_setting_key` → `android.net.vpn.SETTINGS`（API24+ 走 `android.settings.VPN_SETTINGS`）；本机型 `hide_vpn_setting=true` **已隐藏**（A/B） |
| 网络闲置超时（Onyx 电源页里） | 阅读时闲置自动关 WiFi | 5/10/15/30/45/60 分钟、永不（`network_inactivity_timeout_values`） | 键由 JSON 指定：本机 `close_wifi_delay`（框架 `OnyxDeviceService` 读，收到 `update_close_wifi_delay` 生效）（A/B） |
| 网络传书 | WiFi 传书 | — | `com.onyx.jdread.library.ui.WiFiPassBookFragment`、`WifiPassBookEvent`（B） |
| 预设 WiFi | 出厂预置热点 | SSID/密码 | `SettingConfig.getPresetCustomWifiInfo()` → `preset_custom_wifi_ssid` / `preset_custom_wifi_password`，默认 SSID `onyx-ap`（B） |

### 3.2 显示与前光

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 亮度调节（JD 一级项） | 前光档位 | **20 档**：`light_step_array` = 2,3,4,5,7,9,11,13,15,17,19,24,28,32,34,36,37,38,39,40（CTM 机型 `ctm_light_step_array` = 5..228，20 档）；进度 = 档位下标 +1；0 档 = 关闭；“最亮”直达最大档 | `com.onyx.jdread.setting.model.BrightnessModel` → `FrontLightController.setBrightness()/setWarm|ColdBrightness()`（A/B） |
| 前光实际写节点 | 硬件亮度 | 值列表由 `DeviceConfig.front_light_values` 决定（IMX6 内置列表 0,8,…,160）；`setBrightnessValue` 会钳到最大值 | 框架 `android.onyx.brightness.FLBrightnessController`、`android.onyx.hardware.DeviceController.mFrontLightFile` → **`/sys/class/backlight/pwm-backlight.0/brightness`**（另有 `/sys/class/backlight/warm|white/brightness`，本机无）（B） |
| 前光状态记忆 | 亮/灭 + 上次值 | `screen_brightness`（上次值）、`brightness_state_key`（0/1） | 框架（B） |
| 唤醒时打开前照光 | 系统唤醒时自动开前光 | 开/关（`wake_up_summary`：系统唤醒时打开前照光） | `wakeup_front_light_key`；**实际生效键 = `wake_up_brightness_key`**；JSON 里配的 `system_wake_up_front_light_key="wake_up_brightness"`（无 `_key`）与框架读取的键**不一致**，是个坑（A/B/C） |
| 自动开前光（JD） | 打开书时自动开前光 | 开/关（默认 true，`jdread.json.autoOpenLight=true`） | `JDPreferenceManager "auto_open_light"`；`BrightnessControllerModel`、`com.onyx.jdread.main.common.AutoOpenLightHelper`（B） |
| 对比度 | 阅读器灰度校正 | 3 档（自研现为 3 档，原生同概念） | `gamma_correction`（对比度）；`reader/menu/actions/GammaCorrectionAction`（A/B） |
| 双色温前光（CTM） | 冷暖分开调 | 暖/冷各自档位 | `has_no_ctm` 判定 `FrontLightController.hasCTMBrightness()`；`screen_warm_brightness`/`screen_cold_brightness`、`warm_brightness_path`/`cold_brightness_path`（本机无）（B） |

### 3.3 刷新模式与残影清理（重点）

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 极速刷新模式 | 提升翻页速度，残影更明显 | 开/关（`refresh_mode_tips`：开启后大幅提升翻页速度，但残影较明显） | JD `setting/model/SettingRefreshModel.isSpeedRefresh` + `ReaderFastModeUtil.setFastModeConfig()`；Onyx 侧 `UpdateMode.DU/A2`、广播 `action.toggle.a2.mode`（A/B） |
| 刷新频率 | 每翻 N 页全刷一次 | **10 页 / 20 页 / 40 页 / 永不**（`device_setting_page_refreshes`；值 `device_setting_refresh_values` = 10/20/40/0x7FFFFFFF） | JD `RefreshFragment` → `ReaderEpdHelper.setCurrentPageRefreshPage()` → `setGcInterval()` + `ReaderDeviceManager.setGcInterval()`；落 `JDPreferenceManager "refresh_rate"`（默认 **40**，`DEFAULT_GC_INTERVAL=40`）（A/B） |
| 刷新提示文案 | 说明残影 | `refresh_tips`：刷新页面可以消除残影，使页面更加清晰，请根据您的需要进行设置 | A |
| 全刷实现 | GC=全刷 / REGAL=局刷 | `UpdateMode`：None/DU/GU/GU_FAST/GC/ANIMATION/ANIMATION_QUALITY/GC4/REGAL/REGAL_D | `ReaderEpdHelper.applyGCUpdate()`（`EpdController.setViewDefaultUpdateMode(view, GC)`）vs `applyRegalUpdate()`（REGAL）；`com.onyx.android.sdk.api.device.epd.EpdController`（B） |
| **框架级“按压 N 次自动全刷”** | 按 N 次翻页键后框架自动全刷（全局，不限阅读器） | `auto_refresh_press_times`（默认 **5**，0 = 关） | 框架 `PhoneWindowHelper.autoRefreshAfterCertainNumber()` → `ViewUpdateHelper.applyGCOnce()`；**仅当前前台不是系统 App 时执行**（B/C） |
| **一键全刷广播** | 任何 App 立即全刷 | 广播 `refresh_screen` | 框架 `PhoneWindowHelper.fullRefreshScreen()`（B） |
| 硬件全刷（我们已停用） | 面板级全刷 | 不采纳 | 教训：不要写 `/sys/class/graphics/fb0/blank`；改用上面的广播 |

### 3.4 电源与睡眠

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 休眠 | 无操作多久休眠 | `screen_screen_off_values`：1 分/5 分/10 分/30 分/永不（`-1` → 文案 `never_sleep` 永不）；本机型 imx6-kitkat 变体为 1/5/10/30 分 | `auto_sleep_timeout_key`；`PowerUtil.setCurrentTimeoutValue(ctx, 1, v)` → **`Settings.System screen_off_timeout`**（A/B） |
| 关机延迟 | 自动关机 | `power_off_timeout_values`：15 分/30 分/60 分/永不（imx6 变体：15/30/60 分/12 h/24 h/永不） | `auto_power_off_timeout_key` → **`Settings.System auto_poweroff_timeout`**（A/B） |
| 自动关机（JD 熄屏页里） | 一键开/关自动关机 | 开 → 写 7200000 ms（2 h）；关 → 写 0 | `AutoPowerModel.setupAutoPowerOffTime()`（B） |
| 电池使用情况 | 看电量消耗来源 | — | `power_usage_key` → `android.intent.action.POWER_USAGE_SUMMARY`（A/B） |
| 充电时保持常亮（我们已有） | 插电不灭屏 | 开/关 | 系统 `stay_on_while_plugged_in`（在框架 `SETTINGS_TO_BACKUP` 列表里，B） |
| 低电提示 | 低电量弹窗 | — | `com.onyx.jdread.hw.note.menu.popup.DialogAlertLowPowerMessage`、`LowPowerEvent`（B） |

### 3.5 时间与语言

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 自动确定日期和时间 | 联网/NTP 对时 | 开/关（关时下面两项可编辑） | `auto_time_setting_key`（`date_time_auto`），依赖项 `date_config_key`/`time_config_key`（A） |
| 设置日期 / 设置时间 | 手动设置 | 日期选择 / 时间选择 | `date_config_key`、`time_config_key`（A） |
| 使用 24 小时格式 | 24 h/12 h | 开/关 | `set_time_twenty_four_key`（`date_time_24hour`）（A） |
| 选择时区 | 时区 | 列表 | `set_time_zone_key` → `android.settings.TIME_ZONE_SETTING`（API19 判定）（A/B） |
| 时间格式（JD 设备设置第一项） | 12/24 小时 | `is_12_hour_format` 12小时格式 / `is_24_hour_format` 24小时格式 | `hour_format` → `DeviceConfigData.timeFormat`，`UpdateTimeFormatEvent`（A/B） |
| 语言 | 系统语言 | `special_locale_names`：中文 (简体) / 中文 (繁體) | `LocaleSelectActivity`；`com.onyx.jdread.setting.ui.TranslateFragment` 另有 简体中文/英文 切换（A/B） |
| 语言和输入法 → 默认 | 默认输入法 | 列表 | `default_ime_key` → `Settings.Secure default_input_method`（A/B） |
| 语言和输入法 → 文字转语音(TTS) | TTS 设置 | — | `tts_settings_key` → `com.android.settings.TextToSpeechSettings`（或 JSON 指定包/类）（A/B） |
| 简繁转换（阅读器） | 正文简繁互转 | 0 不转 / 1 转简体 / 2 转繁体 | `ReaderConfig.CHINESE_CONVERT_*`、`ChangeChineseConvertTypeAction`（B） |

### 3.6 按键与触摸（重点）

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 按键映射 | 左右键短按/长按行为方案 | `long_short_click_key_map_mode_value` = 1/2/3/4（有触屏机型用 1~4；否则用 `_for_tp_model` 5/6/7/8）；方案说明数组 `long_short_click_key_map_summary` 原文如：左键短按→返回，左键长按→菜单，右键长按→上一页，右键短按→下一页；另有含 **Screen refresh** 的变体 | `key_binding_key` → `KeyBindingSettingUtil.setKeyMapMode()` → **`Settings.System key_map_mode`**（默认 1）（A/B） |
| 确认键长按功能 | 确认键长按做什么 | `long_press_feature_summary`：**Switch front light（开关前光）/ Switch status bar（开关状态栏）**；值 1/2。可见性：仅当 `isEnableKeyBinding()` 为真且设备**没有**触摸屏时显示（本机硬件有触屏 → 原生界面隐藏，但键仍被框架读取） | `dpad_center_long_press_title` → `KeyBindingSettingUtil.setDpadLongPressFeature()` → **`Settings.System long_press_feature`**（默认 1）（A/B） |
| 框架级细粒度键位（隐藏能力） | 左右键四动作完全自定义 | 动作字符串（见 §6.2）：`toggleByConf` / `fullRefreshScreen` / `keyMapA` / `keyMapB` / `toggleFrontLight` / `toggleNaturalLight` / `back_to_home` / `backFunction` / `homeMenu` / `dictionary` / `pageVolUp` / `pageVolDown` / `switchByConf`；键位键名 `left_short`/`left_long`/`right_short`/`right_long`（PageUp=左、PageDown=右；无返回键的机型 Back 也算左） | 框架 `PhoneWindowHelper.workForEntry()`；需 `DeviceController.hasCustomizeKeyMapping()` 为真才启用（B） |
| 翻页键 ↔ 音量键 | 翻页键语义切换 | `switch_key`：0 = 翻页键；非 0 = 音量键（PageUp→24、PageDown→25） | 框架 `PhoneWindowHelper.sendKeyEventBySwitch()`（B） |
| 自动全刷按压次数 | 按 N 次自动全刷 | `auto_refresh_press_times`（默认 5） | 框架（B） |
| 截图组合键 | 组合键截图 | 键 92/93 组合；`support_screenshot` 能力位；广播 `onyx.android.intent.screenshot`；截图旋转角 `screencap_rotation_angle` | 框架 `PhoneWindowHelper.handleScreenShotHotKeyEvent()`（B） |
| 触摸开关 | 关/开触屏（**我们已用 chmod 方案**） | 广播 `action.toggle.touch.screen.state`、`action.disable.touch.screen`、`action.enable.touch.screen`、`action.enable.all.tp.region`、`action.disable.tp.exclude.bar.region`；节点 `/sys/devices/platform/onyx_misc/input_disable`（0 开 / 1 关，`android.onyx.power.OnyxSysPower`）、`/sys/onyx_misc/captp_disable`、`/sys/onyx_misc/stylus_disable`、`/sys/onyx_misc/hall_ctl` | 框架（B） |
| 硬件能力位 | 有无五向键/返回键 | `five_way_button`、`device_has_back_key`、`page_button`、`custom_key_mapping` | 框架 `DeviceConfig`（B） |

### 3.7 字体与排版

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 字号 | 正文字号 | 预设 6 档：20(X_SMALL)/23(SMALL)/26(MEDIUM)/29(LARGE)/34(X_LARGE)/40(XX_LARGE)；自定义滑杆数组 `text_size` = 11/14/18/24/30/34/40/60/80 | `reader/menu/actions/SettingFontSizeAction`、`ReaderTextModel`、`ReaderConfig.FONT_SIZE_*`（A/B） |
| 字体 | 字体文件 | 目录 `TYPEFACE_ROOT_PATH = /system/fonts/`；已验证 `TYPEFACE_ONE=DEFAULT_TYPEFACE=/system/fonts/FZHei-B01.ttf`（方正黑体）、`TYPEFACE_FOUR=/system/fonts/FZYouH_507R.ttf`（方正悠黑）；共 TYPEFACE_ONE..FOUR 槽位 | `ReaderConfig.Typeface`、`SettingTypefaceAction`（A/B） |
| 行间距 | 行距倍率 | `text_spacing` = 1.0~1.8（步进 0.1） | `SettingLineSpacingAction`（A/B） |
| 段落间距 | 段间距 | 默认 1（`DEFAULT_CUSTOM_PARAGRAPH_SPACING`） | `SettingParagraphSpacingAction`、`SettingParagraphSpacingEvent`（B） |
| 上下边距 / 左右边距 | 页边距 | 默认上下 5、左右 12；自定义左右 3（`DEFAULT_MARGIN_LEFT/RIGHT=12`、`DEFAULT_CUSTOM_TOPANDBOTTOM_MARGIN=5`、`DEFAULT_CUSTOM_LEFTANDRIGHT_MARGIN=3`） | `SettingUpAndDownSpacingAction`、`SettingLeftAndRightSpacingAction`（B） |
| 横竖屏 | 阅读方向 | `VERTICAL=0` / `HORIZONTAL=1` | 键 `readerViewOrientationKey`；`ScreenOrientationEvent`、`UpdateScreenOrientationRequest`（B） |
| 翻页区域 | 点击/按键翻页布局 | 右手 0 / 左手 1 / 全屏 2 | `JDPreferenceManager "reader_page_turn"`（`Constants.SP_PAGE_TURN_KEY`）；`ReadSettingHelp.setPageFlipMode()`、`PageFlipSettingModel`（left/right/full）（B） |
| 进度显示方式 | 显示页码还是百分比 | `Display page number` 按页显示进度 / 百分比 | `ReadSettingHelp.isDisplayPageNumber()`（默认 false → 百分比）（A/B） |
| 阅读显示时间 | 页眉显示时间 | 开/关（默认 true） | `ReadSettingHelp.setDisplayTime()`（A/B） |
| 书架显示进度 | 书架行显示阅读进度 | 开/关（默认 true） | `Constants.SP_LIBRARY_DISPLAY_PROGRESS = "library_display_progress"`（A/B） |
| 自动上传 | 云同步 | 开/关（JD 账号） | `Cloud storage`、`CloudStorageToggleEvent`（A/B） |

### 3.8 存储

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 存储 | 总容量/已用/可用 | 保留 2 位小数（GB） | `StorageSettingActivity` + `StorageSizeUtil.getTotalStorageAmountInGB()/getFreeStorageInGB()`；或系统页（`use_system_storage_page`，默认 true）（A/B） |
| 限定内置存储只扫描 Books | 缩小扫描范围 | 开/关（默认关） | `scan_on_storage` → 真实键 `scanOnStorage`（A） |
| 限定 SD 卡只扫描 Books | 同上 | 开/关 | `scan_on_SDCard` → `scanOnSDCard`（A） |
| 插入 SD 卡后自动扫描书库 | 自动扫描 | 开/关（默认 true） | `library_sd_scan_option_key` → `library_sd_scan_option`（A） |
| 与 PC 断开后自动扫描书库 | 自动扫描 | 开/关（默认 true） | `library_pc_scan_option_key` → `library_pc_scan_option`（A） |
| 打开最后阅读文件 | 开机直接续读 | 开/关 | `open_last_document` → `keyOpenLast`（A） |
| 主页设定 | 首页显示什么 | `homepage_preference`：Show recently read books / Show new added books（值 `RecentlyRead`/`NewAdded`）（A） |
| 书架显示标题代替文件名 | 显示书名 | 开/关 | `library_display_preference_key`（A） |
| 更新预留空间 | 系统更新需留空间 | JDRead-1：下载前需 800 MB、安装前 550 MB、常规需 100 MB | `jdread.json`（A） |
| 默认目录 | 出厂创建 | `Books` / `Notes` / `Log` | `jdread.json.defaultFolder`（A） |

### 3.9 应用与默认应用

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 应用管理 | 应用列表（装/卸/停用） | — | `application_management_key` → `android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS`（A/B） |
| 未知来源 | 允许装非市场应用 | 开/关（**开启时先弹 `install_all_warning` 警告对话框**） | `unknown_resource_key` → `ApplicationSettingUtil.setNonMarketAppsAllowed()`（A/B） |
| USB 调试模式 | ADB 开关 | 开/关（**开启时先弹 `adb_warning_title/msg` 警告**） | `usb_debug_key` → `ApplicationSettingUtil.setADBEnabled()`（A/B） |
| DRM 设置 | DRM 配置 | — | `drm_setting_key` → `SettingConfig.getDRMSettingIntent()`（本机型 `hide_drm_setting=true` 隐藏）（A/B） |
| 校准 | 触屏/电磁校准 | — | `calibration_key` → `com.onyx.android.tscalibration`（JSON 可换包/类）（A/B） |
| 生产测试 | 工厂测试 | — | `setting_production_test` → `com.onyx.android.production.test/.ProductionTestMainActivity`（主界面另有“清理测试 App 图标”按钮，`test_apps` = com.onyx.test / com.onyx.android.production.test / com.onyx.android.screenmanager）（A/B） |
| 错误收集 | 上报入口 | — | `setting_error_report` → `SettingConfig.getErrorReportAction()`（B） |
| 声音 → 触摸提示音 | 触摸音效 | 开/关（默认关） | `touch_sound_key` → `Settings.System "sound_effects_enabled"`（A/B） |

### 3.10 恢复出厂 / 数据备份

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 恢复出厂 | 清空设备 | — | `factory_reset_key` → `SettingConfig.getFactoryResetIntent()` = `android.settings.MASTER_CLEAR`（API19 判定）或 `com.android.settings.Settings` + `:android:show_fragment=com.android.settings.MasterClear`；框架侧 `android.onyx.MasterClearHelper`（A/B） |
| 数据备份 | 本应备份/恢复 | — | `data_backup_key` 在 `security_setting.xml` 里有条目，但 `SecurityPreferenceFragment` **只给 `factory_reset_key` 绑了点击监听** → 实测该项点了没反应（A/B，属原生残留） |
| 强制下线（隐藏） | 风控锁机 | 布尔 | `JDPreferenceManager "is_force_outage"`；`SaveDeviceLockFlagAction`、`device_lock_dialog_tips`（您的设备已被锁定…）（B） |

### 3.11 辅助功能 / 简易模式

| 名称 | 说明 | 证据 |
| --- | --- | --- |
| 辅助功能 | `libsetting` 里**没有**独立的辅助功能分组；无障碍相关项保留在系统 `com.android.settings`（本机设置入口 `com.android.settings/.Settings`），且其 UI 为触屏设计 → 触屏禁用后不可用 | A（`res/xml/` 全量清单无辅助功能页） |
| 简易模式（框架级） | 框架有 `Settings.System.ENABLE_SIMPLE_MODE` 开关与 `DeviceConfig.display_simple_mode`、`SIMPLE_STATUS_BAR_HIDE_ID`（决定简易模式下隐藏哪些状态栏图标） | B，`android.onyx.hardware.DeviceController.setSimpleMode()` |
| 其他系统级可写键 | `show_touches`（显示触摸点）、`long_press_timeout`（长按超时）、`accelerometer_rotation`/`user_rotation`（旋转），都在框架 `Settings.java` 里 | B |

### 3.12 系统更新 / 关于 / 设备信息

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 固件更新（Onyx） | 本地/在线固件升级 | — | `setting_ota`（`firmware_number_title` 软件版本 :）→ `FirmwareOTAActivity` + `manager/OTAAdmin` + `CheckLocalFirmwareLegalityAction/Request`（A/B） |
| 系统更新（JD） | 检查更新/下载/安装/版本历史 | 文案：`check_update` 检查更新、`download_update_package` 下载更新包、`upgrade_immediately` 立即升级、`update_history_empty` 版本更新历史为空；空间不足文案 `no_space_to_download_system_upgrade_package` | `SystemUpdateFragment`、`CheckSystemUpdateAction`、`DownloadPackageAction`、`SystemUpdateHistoryAction`、`SettingUpdateModel`（`download_version`）；**全程联网 + 京东后端**（A/B） |
| 版本信息（Onyx OTA 页三行） | 型号/安卓版本/软件版本 | `model_number_title` 设备型号 : / `android_version_number_title` 安卓版本 : / `firmware_number_title` 软件版本 : | `model_spec_key`、`android_version_spec_key`、`firmware_spec_key`（A） |
| 设备信息（JD） | 型号/系统版本/MAC/编号/存储 + 恢复出厂 + 版权声明 | `device_model_format` 设备型号：%s、`device_version_format` 系统版本：%s、`device_mac_address_format` MAC地址：%s、`device_serial_format` 设备编号：%s、`device_store_format` 存储信息：剩余%1$sGB/共%2$dGB、`reset` 恢复出厂设置、`copyright_notice_and_terms_of_service` 版权声明与服务条款 | `DeviceInformationModel` → `DeviceInformationEvent`（A/B） |
| 关于（Onyx 主页面头部） | 机型 + ID + 版本 | — | `DeviceMainSettingActivity`：`new ModelInfo(Build.MODEL, Build.ID, Build.VERSION.RELEASE, R.drawable.device_logo)`（B） |
| 设备详情（隐藏） | VCOM/条码/电磁屏版本/USB 调试 | `vcom`(VCom)、`barcode`(屏幕条码)、`digitizer_fw`(电磁屏版本) | `vcom_key`、`barcode_key`、`digitizer_fw_key`；条码图路径 `data/local/assets/device_screen_barcode.png`；**Edu 机型需 2 秒窗口内连点 5 次**才进（`still_need_times_to_activate`：尚需点击%1$d次以进入设备信息设置.）（A/B） |

### 3.13 屏幕设置 / 屏保 / 密码 / 孵化器（JD 设备设置）

| 名称 | 作用 | 取值/选项 | 键 / 类（证据） |
| --- | --- | --- | --- |
| 屏幕设置 / 屏保类型 | 待机图 | 本地图来源目录 `/system/media/`（`SYSTEM_MEADIA`）；选中后按屏幕尺寸缩放/旋转并**保存为 `/data/local/assets/images/` 下的 jpg**（`STANDBY_PIC_DIRECTORY`，后缀 `-1.png`，最少 3 张 `STANDBY_PIC_MINIMUM`） | `ScreenSaversModel`/`ScreensaversFragment`、`LoadScreenSaversPicAction`（`RxLoadPicByPathRequest`）、`ScreenSaversUtil.saveScreen()`（A/B） |
| 广告推荐（屏保联网） | 在线推荐屏保 | 开/关 | `Constants.IS_OPEN_AD_RECOMMEND = "is_open_ad_recommend"`、`LockScreenADRecommendHelp`、`GetADListAction`；文案 `screen_saver_ad_already_open_tips`（广告推荐已开启,不能修改本地屏保图片）（B） |
| 开机图 | 开机画面 | — | `SaveBootPicAction` → `JDPreferenceManager "screen_saver_key"`（B） |
| 密码设置 | 开机/解锁密码 | 4~12 位数字（`PASSWORD_MIN_LENGTH=4`/`PASSWORD_MAX_LENGTH=12`）；失败计数 `password_unlock_fail_count`、锁定超时 `password_unlock_fail_expired`（>%d 次锁定）；文案：密码不能为空/密码格式错误,请输入%1$d位数字/密码有误/密码输入错误，您还剩%d次输入机会/密码输入错误超过了%d次，设备已锁定；密码找回（二维码） | `PswSettingModel`、`PswFailModel`、`PswFindModel`、`UnlockFragment`、`PasswordSettingFragment`；密码用 AES/ECB/PKCS5Padding 加密（`Constants.AES_KEY_FIND_PSW`）（A/B） |
| 孵化器（实验室） | 内部开关页 | 显示返回键（`BackKeyUtil.showBackKeyFromSP()`）、编辑原文（`edit_origin_text_key`，默认关）、讯飞输入法、返回行为（`is_go_back`）、软/硬返回键能力（来自 `jdread.json`） | `LaboratoryModel`；标题文案 `laboratory` 孵化器（A/B） |
| 阅读设置（设备设置项） | 阅读相关的项目 | `read_setting` 数组：`library_display_progress` 书架显示进度 / `display_time` 阅读显示时间 / `display_page_number` 按页显示进度 / `cloud_storage` 自动上传 / `page_flip_setting` 阅读翻页设置 / `reading_tools` 阅读工具 | `ReadSettingModel` + `ReadSettingAdapter`（A/B） |
| 阅读工具 | 词典/翻译/导出 | `dictionary` 词典（金山词典 `com.kingsoft`、现代汉语词典）、`translation` 翻译、`associated_with_the_email/impression_notes` 关联邮箱/印象笔记、导出到本地 `/Notes` | `ReadingToolsModel`、`DictionaryModel`、`ExportHelper`（A/B） |

---

## 4. 我们该补哪些（优先级 · 难度 · 权限 · 按键可操作性）

判定口径：**按键可操作**＝仅用方向键/确定/返回即可完成（不调系统弹窗、不依赖触屏）。
难度：★ 半天内、★★ 1 天、★★★ 2 天以上或需系统侧配合。

| # | 建议项 | 原生对标（键/类） | 优先级 | 难度 | root/系统权限 | 按键可操作 | 一句话理由 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | **自动关机**（关/15 分/30 分/60 分/2 h/永不） | `Settings.System auto_poweroff_timeout` | 高 | ★ | 无（普通 App + WRITE_SETTINGS） | 是 | 原生三档电源策略里的第二档，我们只有息屏；断电不彻底会持续耗电，电纸书常被塞包里 |
| 2 | **WiFi 闲置自动关闭** | `Settings.System close_wifi_delay`（框架 `OnyxDeviceService` 读） | 高 | ★ | 无 | 是 | 原生“网络闲置超时”，我们 WiFi 常开；夜间自动关 WiFi 省电且不影响阅读 |
| 3 | **唤醒时自动开前光** | `Settings.System wake_up_brightness_key`（框架 `DeviceController`/`BrightnessController` 读） | 高 | ★ | 无 | 是 | 原生 `wake_up_title` 的语义；夜里按确定键亮屏即亮灯，不必再进前光页。**注意原生 JSON 里配的键名（`wake_up_brightness`）与实际读取键不一致，抄功能时以 `wake_up_brightness_key` 为准** |
| 4 | **翻页 N 次自动全刷（全局）** | `Settings.System auto_refresh_press_times`（默认 5，框架 `ViewUpdateHelper.applyGCOnce`） | 高 | ★ | 无 | 是 | 原生有两套：App 内每 N 页（`refresh_rate`）与**框架级按 N 次**；后者对所有界面生效，正好补我们“只在阅读器里清残影”的短板 |
| 5 | **一键全屏刷新（清残影）** | 广播 `refresh_screen` | 高 | ★ | 无 | 是 | 框架自带的安全全刷通道；比自绘/写 fb 节点安全，适合做“长按返回/高级设置里的立即全刷” |
| 6 | **极速刷新模式开关** | `ReaderFastModeUtil.setFastModeConfig()` / `UpdateMode.DU` / 广播 `action.toggle.a2.mode` | 高 | ★★ | 无（App 侧） | 是 | 原生 `refresh_mode`：翻页速度与残影的取舍开关，电纸书用户最常调的一个 |
| 7 | **按键自定义（左右键短按/长按四动作）** | `Settings.System left_short/left_long/right_short/right_long` + `key_map_mode` + `long_press_feature` | 高 | ★★ | 无 | 是 | 用户点名要的项；原生 `key_binding_key` 方案表（左键短按→返回…含 Screen refresh 变体）可直接翻译成我们的按键表 |
| 8 | **确认键长按行为**（开关前光 / 开关状态栏 / 关闭） | `Settings.System long_press_feature`（1=前光，2=状态栏）；原生在有触屏的机型上隐藏该项，但框架照读 | 高 | ★ | 无 | 是 | 原生 `dpad_center_long_press_title`，一个开关换“盲操前光”，与我们的按键-only 交互天然契合 |
| 9 | **睡眠屏 / 待机图**（本地图 + 启用/停用） | `/data/local/assets/images/<name>-1.png`（≥3 张，`STANDBY_PIC_MINIMUM`）、来源 `/system/media/` | 高 | ★★ | 需读写 /data/local（root 或 system uid；只读展示可用 /sdcard 替代） | 是 | 原生的“屏幕设置→屏保类型”，也是待补清单里明确的一项；建议**只做本地图，不接广告推荐** |
| 10 | **简繁转换** | `ReaderConfig.CHINESE_CONVERT_*`（0/1/2） | 中 | ★★ | 无 | 是 | 原生阅读器能力，中文 TXT 常见繁体源；我们只有字体/字号，缺这一项 |
| 11 | **段落间距** | `SettingParagraphSpacingAction`（默认 1） | 中 | ★ | 无 | 是 | 原生排版有 行距+段距 两项，我们只有行距；TXT 排版观感提升明显 |
| 12 | **阅读进度显示方式 + 页眉时间** | `Display page number`(按页/百分比)、`Display time`(默认开) | 中 | ★ | 无 | 是 | 原生两项独立开关（`ReadSettingHelp`），我们目前是固定样式 |
| 13 | **翻页区域（右手/左手/全屏）** | `reader_page_turn` = 0/1/2 | 中 | ★ | 无 | 是 | 原生 `page_flip_setting`；对纯按键机型可退化为“左右键/上下键哪组翻页”的语义 |
| 14 | **书库扫描策略（限定 Books 目录 / 挂载后自动扫描）** | `scanOnStorage`、`scanOnSDCard`、`library_sd_scan_option`、`library_pc_scan_option`、`keyOpenLast` | 中 | ★ | 无 | 是 | 原生 `user_setting` 五项；我们书库全盘扫描在大卡上会变慢 |
| 15 | **主页设定（最近阅读 / 新增书籍）+ 书架进度显示** | `homepage_preference`（RecentlyRead/NewAdded）、`library_display_progress` | 中 | ★ | 无 | 是 | 原生首页可配；和“书库分组”同属用户点名的书库体验补齐 |
| 16 | **前光档位对齐为 20 档** | `light_step_array` 20 档（2…40）；硬件值另算（`DeviceConfig.front_light_values`） | 中 | ★ | 无 | 是 | 我们直写 0–64 的原始值；原生是“20 档 UX + 硬件值映射”，抄档位表能避免低亮度段手感不均 |
| 17 | **应用管理（启停第三方 App）** | `application_management_key` → 系统 Manage applications | 中 | ★★ | root（`pm disable/enable`） | 是 | 原生入口跳系统页（触屏不可用）；我们自绘列表 + `pm` 命令即可，瘦身/省电利器 |
| 18 | **自动时间（NTP 对时）** | `auto_time_setting_key` | 中 | ★★ | 无（需网络） | 是 | 原生“自动确定日期和时间”；设备 RTC 漂移时不必手动改 |
| 19 | **触摸开关（自测/应急）** | 广播 `action.toggle.touch.screen.state` / 节点 `/sys/devices/platform/onyx_misc/input_disable` | 低 | ★ | root（写节点） | 是 | 比 chmod /dev/input/event1 更“正规”的一条路，留作隐藏项便于排障 |
| 20 | **蓝牙音频/TTS 路由信息** | `tts_settings_key`、JD TTS 相关事件 | 低 | ★★ | 无 | 是 | 蓝牙页已有，但原生的“文字转语音输出”我们还没有；优先级取决于是否要做听书 |
| 21 | **未知来源 / USB 调试开关** | `unknown_resource_key`、`usb_debug_key` | 低 | ★ | 系统设置权限 | 需自研警告页替代系统弹窗 | 原生都有警告弹窗（按键可能点不到），且开启 ADB 有安全代价 |
| 22 | **恢复出厂** | `factory_reset_key`（MASTER_CLEAR）/ 框架 `MasterClearHelper` | 低 | ★★ | root | 需自研二次确认（原生走系统页） | 破坏性操作，且必然跳系统界面；建议继续用“两次确定”式自研方案而非抄系统入口 |

> 已在自研中实现、无需再补（本次对标确认无缺口）：WiFi 页（星级/连接/长按忘记）、前光页、息屏时间、充电常亮（`stay_on_while_plugged_in`）、翻页刷新间隔、电池页、时间页、关于/存储/高级设置、清空阅读记录、**蓝牙页**（源码树已有 `BluetoothPage`）。

---

## 5. 不适用 / 不建议抄的项

| 项 | 原生出处 | 不抄的理由 |
| --- | --- | --- |
| 系统更新 / 固件更新（含版本历史、下载、安装） | `SystemUpdateFragment`、`CheckSystemUpdateAction`、`FirmwareOTAActivity`、`OTAAdmin` | 全程联网 + 京东后端校验 + 型号校验；一旦失败可能变砖，且我们已 root 改过 `/system`，OTA 会与既有改动冲突 |
| 帮助与反馈 / 关联邮箱 / 关联印象笔记 / 词典下载 / 导出到邮箱或笔记 | `FeedbackModel`、`ExportHelper`、`RxDictionaryListLoadRequest` | 依赖 JD 账号 + 登录态 + 网络；与我们“本机可用的极简系统”目标相反 |
| 云存储 / 自动上传 | `Cloud storage`、`CloudStorageToggleEvent` | JD 账号体系；涉及上传用户书籍 |
| 屏保广告推荐（在线推荐图） | `LockScreenADRecommendHelp`、`GetADListAction`、`is_open_ad_recommend` | 联网拉广告，隐私与流量都不划算；本地待机图足够 |
| 屏幕条码 / VCOM / 电磁屏版本 / 生产测试 / 校准 | `barcode_key`、`vcom_key`、`digitizer_fw_key`、`setting_production_test`、`calibration_key` | 工厂/售后用途；校准需触屏；生产测试 App 不在我们镜像里 |
| DRM 设置 | `drm_setting_key`（本机型 `hide_drm_setting=true` 已隐藏） | 出厂已隐藏，且依赖系统组件 |
| VPN | `vpn_setting_key` | 需要系统凭据/PIN 弹窗（触屏），本机型已 `hide_vpn_setting=true` |
| 密码设置（4–12 位数字、失败锁定） | `PswSettingModel`、`UnlockFragment` | 依赖触屏数字键盘；忘密码 + 失败锁定会把设备锁死（我们已有 root 与自研启动链，风险不对称） |
| 孵化器里的“讯飞输入法 / 编辑原文” | `LaboratoryModel` | 需要输入法 App + 触屏输入；对纯按键阅读器无意义 |
| 两个系统警告弹窗（未知来源 / ADB） | `install_all_warning`、`adb_warning_title/msg` | 原生用 `OnyxAlertDialog`（触屏按钮）；按键-only 条件下可能无法操作 → 要么不抄，要么自研页内确认 |
| 强制下线 / 设备锁 | `is_force_outage`、`SaveDeviceLockFlagAction`、`device_lock_dialog_tips` | JD 风控逻辑，会主动锁机；绝对不能复用 |
| 一切跳系统设置界面的入口（Settings / WifiSettingsActivity / 蓝牙系统页 / 时区选择 / TTS 选择 / 应用管理 / MASTER_CLEAR） | `SettingConfig.get*Intent()`、`SettingCategory.getConfigIntentByCategory()` | 触屏已禁用，跳过去就是死界面；我们一律自研页面 |
| 硬件全刷（写 `/sys/class/graphics/fb0/blank` 一类） | 我们自己的踩坑记录 | 实测会把 EPD 面板搞成显示异常；改用框架 `refresh_screen` 广播 |
| 双色温（CTM）前光 | `hasCTMBrightness`、`screen_warm/cold_brightness` | 本机无此硬件（节点 `/sys/class/backlight/warm|white/brightness` 不存在） |

---

## 6. 可直接复用的技术资产（速查表）

### 6.1 `Settings.System` 键（`settings get/put system <key>`）

| 键 | 含义 | 默认/取值 | 谁读它 |
| --- | --- | --- | --- |
| `key_map_mode` | 按键映射方案 | 默认 1；1~4（有触屏机型）或 5~8 | 框架 `PhoneWindowHelper.sendByKeyMapA/B()` |
| `long_press_feature` | 确认键长按功能 | 默认 1；1=开关前光，2=开关状态栏/全屏 | 框架 `PhoneWindowHelper.toggleByConfig()` |
| `switch_key` | 翻页键语义 | 0=翻页键，非 0=音量键 | 框架 `sendKeyEventBySwitch()` |
| `left_short`/`left_long`/`right_short`/`right_long` | 四动作自定义（动作字符串） | 空 = 用默认；需 `custom_key_mapping=true` | 框架 `workForEntry()` |
| `auto_refresh_press_times` | 按 N 次自动全刷 | 默认 5；0=关 | 框架 `autoRefreshAfterCertainNumber()` |
| `screen_off_timeout` | 休眠 | 60000/300000/600000/1800000/-1（JSON 定义） | 框架/`PowerUtil` |
| `auto_poweroff_timeout` | 自动关机 | 900000/1800000/3600000/-1（imx6：+43200000/86400000） | 框架 |
| `close_wifi_delay` | 网络闲置关 WiFi | 300000…3600000/-1 | 框架 `OnyxDeviceService` |
| `wake_up_brightness_key` | 唤醒开前光 | 默认 1（>0 生效） | 框架 `BrightnessController`/`DeviceController` |
| `screen_brightness` | 前光当前值 | 硬件值（不是档位） | 框架 `FLBrightnessController` |
| `brightness_state_key` | 前光开/关状态 | 0/1 | 框架 |
| `stay_on_while_plugged_in` | 充电常亮 | 位掩码 | 系统/框架备份列表 |
| `wifi_use_static_ip`/`wifi_static_ip`/`wifi_static_gateway`/`wifi_static_netmask`/`wifi_static_dns1`/`wifi_static_dns2` | 静态 IP | 字符串 | 框架 Wifi 层 |
| `sound_effects_enabled` | 触摸音效 | 0/1 | 系统 |
| `ENABLE_SIMPLE_MODE`(`enable_simple_mode`) | 简易模式 | 0/1 | 框架 `DeviceController.setSimpleMode()` |
| `screen_warm_brightness`/`screen_cold_brightness` | CTM 冷暖亮度 | — | 框架（本机无硬件） |

> 注：`Settings.System` 还有 `SETTINGS_TO_BACKUP` 白名单（`android/provider/Settings.java`），恢复出厂/换机时会带上这些键——说明这些键是平台“正式成员”，写它们不会破坏系统。

### 6.2 框架广播 / 键位动作字符串

| 广播 action | 作用 |
| --- | --- |
| `refresh_screen` | 立即全屏刷新（清残影） |
| `action.toggle.a2.mode` | 切换 A2 极速刷新 |
| `brightness_value_change_action` | 前光变化通知 |
| `action.disable.touch.screen` / `action.enable.touch.screen` / `action.toggle.touch.screen.state` | 触屏开关 |
| `action.enable.all.tp.region` / `action.disable.tp.exclude.bar.region` | 触摸区域控制 |
| `onyx.android.intent.screenshot` | 触发截图 |
| `onyx.android.intent.send.key.event` | 由框架注入按键事件（可用来模拟键） |
| `onyx.android.intent.send.update.scheme.event` / `onyx.android.intent.reset.update.scheme.event` | EPD 刷新方案下发/复位 |
| `onyx.android.intent.enable.debug.log` / `...disable.debug.log` | 调试日志 |
| `com.onyx.action.SHOW_POWER_OFF_DIALOG_ACTION` | 显示关机对话框 |
| `com.android.systemui.HOME_BUTTON_CLICK` | 回桌面 |
| `onyx.settings.action.wifi` / `onyx.settings.action.cancel.wifi.detect` | 打开 WiFi / 取消 WiFi 探测 |
| `ctp.status.change`、`oec.config.change`、`action.input.event` | CTP/OEC/输入事件 |

键位动作字符串（`left_*`/`right_*` 可填）：`backFunction`(=返回键 4)、`homeFunction`(=Home 3)、`homeMenu`、`dictionary`、`pageVolUp`、`pageVolDown`、`fullRefreshScreen`、`keyMapA`、`keyMapB`、`toggleFrontLight`、`toggleNaturalLight`、`switchByConf`、`triggerByConf`、`back_to_home`；可直接填数字键码字符串（`KeyEvent.keyCodeToString(3/4/82/92/93)`）。

### 6.3 设备节点

| 路径 | 用途 | 备注 |
| --- | --- | --- |
| `/sys/class/backlight/pwm-backlight.0/brightness` | 前光亮度 | 框架与自研都用它；本机 0666 可直接写（0–64） |
| `/sys/devices/platform/onyx_misc/input_disable` | 输入总开关（0 开 / 1 关） | 框架 `OnyxSysPower` |
| `/sys/onyx_misc/captp_disable`、`/sys/onyx_misc/stylus_disable`、`/sys/onyx_misc/hall_ctl` | 电容触摸/手写笔/霍尔 | 框架字符串表 |
| `/data/local/assets/images/` | 待机图目录（`-1.png` 约定，≥3 张） | JD 屏保 |
| `/system/media/` | 屏保图来源目录 | JD 屏保 |
| `/system/fonts/` | 字体根目录（`FZHei-B01.ttf` 默认、`FZYouH_507R.ttf`） | 阅读器换字体 |

### 6.4 原生取值数组（`res/values/arrays.xml`）

| 数组 | 值 |
| --- | --- |
| `light_step_array` | 2,3,4,5,7,9,11,13,15,17,19,24,28,32,34,36,37,38,39,40（20 档） |
| `ctm_light_step_array` | 5,10,22,…,228（20 档，CTM 机型） |
| `device_setting_page_refreshes` / `device_setting_refresh_values` | 10 页/20 页/40 页/永不 ↔ 10/20/40/0x7FFFFFFF |
| `time_array` / `time_value_array` | 15/30/60/90 分 ↔ 15/30/60/90 |
| `text_size` | 11,14,18,24,30,34,40,60,80 |
| `text_spacing` | 1.0…1.8（步进 0.1） |
| `speed_step_array` / `volume_step_array` | 5…100；0…15（TTS 语速/音量档） |
| `long_press_feature_summary` / `_value` | Switch front light / Switch status bar ↔ 1/2 |
| `long_short_click_key_map_mode_value` / `_for_tp_model` | 1,2,3,4 ↔ 5,6,7,8 |
| `long_short_click_key_map_summary`（原文示例） | "Left button (short press) -> Back / Left button (long press) -> Menu / Right button (long press) -> Page up / Right button (short press) -> Page down" |
| `homepage_preference` / `_values` | Show recently read books / Show new added books ↔ RecentlyRead/NewAdded |
| `wifi_signal` / `wifi_status` | Poor/Fair/Good/Excellent；Scanning…/Connecting…/Connected… |

### 6.5 关键类索引

| 类 | 作用 | 位置 |
| --- | --- | --- |
| `com.onyx.android.libsetting.SettingConfig` | 机型 JSON 解析、顶层条目、超时可选值、各系统键名 | classes2 |
| `com.onyx.android.libsetting.data.SettingCategory` | 分类 → Activity 映射（`getConfigIntentByCategory`） | classes2 |
| `com.onyx.android.libsetting.util.SystemSettingUtil` | `Settings.System` 读写的唯一出口 | classes2 |
| `com.onyx.android.libsetting.util.KeyBindingSettingUtil` | `key_map_mode` / `long_press_feature` | classes2 |
| `com.onyx.android.libsetting.util.PowerUtil` | 三类超时（关机/息屏/WiFi 闲置）+ 唤醒前光 | classes2 |
| `com.onyx.android.libsetting.manager.BluetoothAdmin` / `AudioAdmin` / `OTAAdmin` | 蓝牙/音量/OTA | classes2 |
| `com.onyx.android.libsetting.view.activity.{DeviceMain,Network,Wifi,Bluetooth,DateTime,LanguageInput,LocaleSelect,Storage,Application,Security,Sound,Power,User,FirmwareOTA,ProductDetail}*Activity` | 各设置页 | classes2 |
| `com.onyx.android.sdk.api.device.FrontLightController` / `epd.{EpdController,UpdateMode}` | 前光 / EPD 刷新模式 | classes2 |
| `com.onyx.android.sdk.wifi.WifiAdmin` / `data.KeyBinding` / `data.CustomBindKeyBean` | WiFi 管理 / 按键绑定数据 | classes2 |
| `com.onyx.jdread.setting.*`（`SettingFragment`、`DeviceConfigModel`、`ReadSettingModel`、`ScreenSaversModel`、`SettingLockScreenModel`、`AutoPowerModel`、`LaboratoryModel`、`PswSettingModel`、`BrightnessModel`、`DeviceInformationModel`、`SettingRefreshModel`、`RefreshFragment`、`LockScreenFragment`、`BrightnessFragment`） | JDRead 设置页全部模型与页 | classes3 |
| `com.onyx.jdread.reader.epd.ReaderEpdHelper` / `reader.utils.ReaderFastModeUtil` / `reader.menu.common.ReaderConfig` | 全刷间隔 / 极速模式 / 排版常量 | classes3 |
| `android.onyx.util.PhoneWindowHelper` | 按键映射、长按功能、全刷广播、截图组合键 | framework.jar |
| `android.onyx.hardware.DeviceController` / `DeviceConfig` | 前光节点读写、设备能力位 | framework.jar |
| `android.onyx.brightness.{FLBrightnessController,BrightnessController,CTMBrightnessController}` | 前光控制链（节点 + `Settings.System`） | framework.jar |
| `android.onyx.power.OnyxSysPower` / `services.OnyxDeviceService` / `MasterClearHelper` / `ViewUpdateHelper` | 电源与输入开关 / WiFi 闲置 / 恢复出厂 / EPD 更新 | framework.jar |
| `android.provider.Settings`（Onyx 改） | 全部平台设置键常量 + `SETTINGS_TO_BACKUP` 白名单 | framework.jar |

### 6.6 复现命令

```powershell
# 1) 只解资源（不反编译，秒级~分钟级）
D:\jdread\tools\jdk8\jdk\bin\java.exe -jar D:\jdread\tools\apktool_2.9.3.jar `
  d -s -f -o D:\jdread\reverse\settings-survey\apktool-res D:\jdread\reverse\JDRead-release.apk

# 2) 抽 dex（不整包反编译）
#    用 scan-dex.ps1 / map-classes.ps1 先解析 dex class_defs，
#    找出 Onyx libsetting 在 classes2.dex、JDRead 设置在 classes3.dex

# 3) 只反编译相关 dex（JDK17；jadx 1.5.6）
$env:JAVA_HOME='D:\jdread\tools\jdk17\jdk'; $env:JAVA_OPTS='-Xmx3g'
D:\jdread\tools\jadx\bin\jadx.bat --no-res -j 6 -d D:\jdread\reverse\settings-survey\src-onyx `
  D:\jdread\reverse\settings-survey\dex\classes2.dex
D:\jdread\tools\jadx\bin\jadx.bat --no-res -j 6 -d D:\jdread\reverse\settings-survey\src-jd `
  D:\jdread\reverse\settings-survey\dex\classes3.dex

# 4) 设备框架（含 android.onyx.*，按键/前光/全刷真相都在这里）
D:\jdread\tools\jadx\bin\jadx.bat --no-res -j 6 -d D:\jdread\reverse\settings-survey\src-fw `
  D:\jdread\reverse\settings-survey\framework-classes.dex   # framework.jar 内解出的 classes.dex
```

---

## 7. 风险与坑（抄之前先看）

1. **键名不一致的坑**：`settings_onyx.json` 里 `system_wake_up_front_light_key` 配的是 `wake_up_brightness`，而框架实际读 `wake_up_brightness_key`。抄“唤醒开前光”时以框架键为准；同理 `PowerUtil` 读取的息屏/关机/WiFi 闲置键名都来自 JSON，**本机要用 `screen_off_timeout` / `auto_poweroff_timeout` / `close_wifi_delay`**。
2. **`key_binding_key`（按键映射）默认不出现**：需 `enable_key_binding_key=true`（`settings_debug.json`）才 `setVisible(true)`；且其中的“确认键长按功能”在 `DeviceFeatureUtil.hasTouch()` 为真时会被 `setVisible(false)` 隐藏（本机硬件有触屏 → 原生界面里多半看不到）。我们自研页直接写 `key_map_mode` / `long_press_feature` 即可，不受这两个可见性开关限制；但**改了 `key_map_mode` 会同时影响系统其它 App 的左右键语义**（框架级）。
3. **`left_short/left_long/right_short/right_long` 只在 `custom_key_mapping=true` 时被框架采用**（`DeviceController.hasCustomizeKeyMapping`）。该能力位在框架的 `DeviceConfig` 里，需要读设备 `/system/framework/framework-res.apk` 的 raw 配置才能确认本机是否打开（**本轮为只读分析、未连设备，未验证**）。若为 false，写这四个键不会生效。
4. **`refresh_screen` 广播 vs 硬件全刷**：用广播（框架 GC），不要用 `/sys/class/graphics/fb0/blank`（我们的既有教训：面板显示异常）。
5. **前光值语义**：档位（1~20）≠ 硬件值（0~64 或 0~160）。原生 `FLBrightnessController` 会钳到 `DeviceConfig.front_light_values` 的最大值；我们写 0–64 时应自行钳位，避免超范围。
6. **触摸禁用后的可达性**：原生所有“带警告弹窗/跳系统设置”的项在按键-only 下不可操作（未知来源、ADB、蓝牙系统页、VPN、时区、TTS、应用管理、恢复出厂）。要么自研页内确认，要么不抄。
7. **改设置中心前先备份**：`/sdcard/.gdos/*`（`config`、`reader_config.json`、`bookstate.tsv`、`reading.txt`）与 `/data/local/assets/images/`（待机图）；`settings` 键可用 `settings get system <key>` 先记原值，便于回滚。
8. **`data_backup_key` 是原生残留**（XML 有条目、代码没绑监听）——别照抄成“我们有这个功能”。

---

## 8. 本轮未做/待验证（下一步可做的只读或轻量动作）

1. 用 root 读 `/system/framework/framework-res.apk` 里的 raw JSON（或 `/system/etc/device_config*.json`）确认三件事：`custom_key_mapping`、`front_light_values`（0–64 还是 0–160）、`device_has_back_key`/`five_way_button`。
2. 读 `/system/usr/keylayout/*.kl` 与 `/proc/bus/input/devices` 再对一次硬件真实键位（与 `key_map_mode` 方案表交叉验证）。
3. 反编译 classes.dex（尚未做）可补全：`com.onyx.android.sdk.bt.OnyxBluetoothManager` / `BluetoothData`（蓝牙页的上层封装）、`com.onyx.jd.sdk.utils.JDPreferenceManager`（L2 键的实际存储文件位置与文件名，便于我们读写同一份 SP 与原生互通）。
