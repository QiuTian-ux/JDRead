
# ---- DSH: 开机启动按键桥（把键盘按键翻译成触摸/系统键）----
(
  sleep 20
  /system/bin/sh /system/etc/keybridge.sh >/dev/null 2>&1
) &
