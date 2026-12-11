# 蓝牙键盘 WASD → 方向键 映射（已安装，待键盘回连验证）

日期：2026-09-28

## 做了什么
给这把蓝牙键盘加了一个**设备专属 keylayout**，把 WASD 改成方向键：

| 按键 | 扫描码 | 原映射 | 现映射 |
| --- | --- | --- | --- |
| W | 17 | W | DPAD_UP |
| A | 30 | A | DPAD_LEFT |
| S | 31 | S | DPAD_DOWN |
| D | 32 | D | DPAD_RIGHT |

安装位置与校验：

```
/system/usr/keylayout/Vendor_04e8_Product_7021.kl   9127 B
md5 = a2cb0fafefaffd5851c217df6d5a1003   （与本地 D:\jdread\keylayout-work 完全一致）
权限 -rw-r--r-- root root
```

## 为什么用这个名字
蓝牙键盘在输入子系统里的设备标识是：

```
PRODUCT=5/4e8/7021/1        # bus 5 = 蓝牙, vendor 0x04e8, product 0x7021, version 1
NAME="Broadcom Bluetooth HID"
```

Android 找 keylayout 的顺序是「Vendor_<vid>_Product_<pid>.kl」优先于「设备名.kl」，再优先于 Generic.kl。
所以用 `Vendor_04e8_Product_7021.kl` 只影响这一把键盘，**系统自带的 /system/usr/keylayout/Generic.kl 一个字都没改**。

## 副作用
这把键盘上 W/A/S/D 不再输入字母（变成方向键）。这是预期行为；需要打字母时用软键盘或键盘上的 Fn。

## 当前状态与验证方法
- 重启后键盘没有自动回连（`/proc/bus/input/devices` 里暂时没有它）。**需要把键盘开机 / 按一下任意键**让主机重新连上。
- 回连后验证：
  ```bash
  adb shell "dumpsys input" | grep -A3 "Broadcom Bluetooth HID"
  # 期望看到 KeyLayoutFile: /system/usr/keylayout/Vendor_04e8_Product_7021.kl
  ```
  然后在该键盘上按 WASD，设置页里的焦点应上下左右移动。

## 回滚
```bash
adb shell "su -c 'rm /system/usr/keylayout/Vendor_04e8_Product_7021.kl'"
adb reboot
```
（原始 Generic.kl 备份在 D:\jdread\keylayout-work\Generic.kl，md5 未变）

## 可选的进一步映射（等确认）
- 空格(57) → DPAD_CENTER（确定键，阅读器里比 ENTER 更稳）
- Q(16)/E(18) → PAGE_UP / PAGE_DOWN（翻页）
- ESC(1) → BACK（返回）
