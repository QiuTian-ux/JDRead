
# ---- DSH: 开机启动 GDOS 系统助手（书库快照 + 开书服务 + 状态回报）----
(
  sleep 25
  /system/bin/sh /system/etc/gdosd.sh >/dev/null 2>&1
) &
