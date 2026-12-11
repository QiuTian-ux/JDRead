# 阶段74 · BLE 翻页器调试全记录与经验（今晚的完整教训）

> 时间：2026-10-02 22:00 – 2026-10-03 01:00（3 小时）
> 对象：良值 IINE L1161 三模式控制器（BLE 5.3）
> 结论：**Android 4.4.2 无法使用 BLE HID 设备（系统级缺陷）**；本篇是方法论与踩坑全记录。

---

## 一、问题的正确定义（用户贡献，极重要）

**错误描述**："蓝牙连不上 / 配对不上" → AI 会降智理解为"搜索不到/配对失败"。
**正确描述**：
```
设备：JDRead One（Android 4.4.2）
现象：1) 控制器配对模式 LED 快闪
      2) 系统可搜索到设备
      3) 点击配对后显示"已配对"
      4) 控制器 LED 快闪→慢闪（等待回连），无常亮
      5) 设置里只有"已配对设备"，无"已连接"
      6) 按键无任何输入事件
问题：Bluetooth bonding 成功，但 HID connection 没有建立。
    请分析 Android 4.4 蓝牙 HID 驱动/栈/权限/input 设备识别。
检查：dumpsys bluetooth_manager / dumpsys input / /system/etc/bluetooth /
     HID profile / kernel hidp+uhid / 4.4 对 BLE HID 的兼容性
```
**Android 里"已配对(bonded)" ≠ "已连接(connected)"**——这是整晚所有沟通障碍的根源。

## 二、最终根因（日志实锤）

1. **配对（bonding）：可以成功**（清 LE 状态后，`BLE key type 0x04/0x08/0x20 updated` + `Adding bonded device`）；
2. **HID 连接：永远建不起来**，日志原文：
   ```
   E/bt-btif: Do not find the bg connection mask for the remote device
   W/bt-l2cap: L2CAP - LE - cannot start new connection at conn st: 2
   ```
   → **4.4 的 bluedroid 缺少 BLE HID 的"后台连接机制"（bg connection mask）**，
   控制器地址**零 OPEN_EVT**（HID 连接从未建立）。
3. **结论**：Android 4.4 对 BLE 键盘类设备支持不完整（HOGP 要 4.4.3+ 才完善）——
   **配对能成、连接永不成**。T/C/H 三档全 BLE，全部同一死因。

## 三、关键工具（以后调蓝牙必用）

### 1. 打开蓝牙栈全日志（决定性！）
`/system/etc/bluetooth/bt_stack.conf`（**改前备份**，改后 remount rw 写入）：
```
BtSnoopLogOutput=true      # HCI 字节级抓包 → /sdcard/btsnoop_hci.log
TRC_HCI=5 / TRC_BTIF=5 / TRC_L2CAP=5 / TRC_SDP=5 / TRC_BTM=5  # 原为 2(WARNING)
```
→ 改后 `stop bluetooth; sleep 3; start bluetooth`（或重启），**HID 连接每个环节全部可见**。
**没做这一步之前，所有诊断都是猜**（release 栈默认只记 WARNING）。

### 2. 清 LE 状态机残留（"连不上"的万能第一步）
`su -c 'stop bluetooth; sleep 3; start bluetooth'`
→ 清掉 `conn st: 2` 残留，之后配对/连接可成功。

### 3. 排干扰（血的教训）
**蓝牙键盘的 handle=0 会刷满日志**：`bta_hh_co_data: UHID write`、`BTA_HH_CONN_ST`
**全是键盘的**——**必须按 bd_addr 过滤**（键盘 54:46:6B vs 控制器 c9:40/AF:39/F6:1E/81:7A）。
BLE 设备用**随机地址**，同一设备每次连接地址不同（如控制器出现 4 个地址）。

### 4. 其它
- `getevent -t`（全设备动态监听，root 可读被 chmod 000 的 event）
- `dumpsys input`（看 InputReader 是否注册设备）
- bt_config：`/data/misc/bluedroid/bt_config.xml`，**属主必须 bluetooth:net_bt_stack 660**（改错属主 → bond 无法落盘）
- `input tap` 在原生 Settings 页**无效**（原因未明），keyevent/DPAD 有效

## 四、ElderHome 侧已落地的改进（保留）

1. **启动自动开蓝牙**（onCreate 无条件 enable——蓝牙关时 getBondedDevices 返空集是坑）；
2. **亮屏自动恢复蓝牙**（btKeepAlive receiver——对抗系统息屏省电关蓝牙）；
3. **断连/配对失败自动清状态**（ACL_DISCONNECTED / BOND_NONE → 关开蓝牙循环，10 秒节流）；
4. **INPUT_DEVICE profile 常驻注册**（4.4 的 HID Host 需要 app 持有 proxy）；
5. **KeyRouter 全键码映射**（W/S/Enter/D/X/Z/DPAD/音量键/媒体键——经典 HID 翻页器插上即用）；
6. **蓝牙密钥备份链**：`device-tmp/btconfig-WITH-KEYS-*.xml`（3 份）——丢失时 root 恢复。

## 五、我（AI）犯的错（必须记住）

1. **犟嘴**：多次未经数据就下"系统不支持"结论（与标点那次同款错误）；
2. **拿错对象**：键盘 handle=0 的数据当成控制器数据，分析了几轮；
3. **蠢建议**：让用户"关掉蓝牙键盘"——**这是触摸禁用设备上唯一的输入工具**，等于让用户自锁；
4. **误解用户**："第一次连上能用还找你"= "我压根连不上"（反问），我却理解为"他连上过"；
5. **在配对/密钥层面反复打转**，直到开 DEBUG 日志才看到真相。

**教训**：①先开全量日志再下结论；②按地址/句柄过滤数据，别拿旁路噪声当证据；
③用户的每句话先假设"他是对的"；④不要在深夜连轴转时做大改。

## 六、出路

1. **换经典蓝牙 HID 翻页器**（认准"非 BLE/支持 Android 4.x/HID 键盘"）——即插即用；
2. 长期：ElderHome 自研 BLE HID host（GATT+HOGP，数天工程）——见 04 待办 29。
