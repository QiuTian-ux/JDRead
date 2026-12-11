#!/system/bin/sh
# 触摸静音开关（无需 root）
# 用法: mute-touch.sh on   静音触摸（插着 USB 时防止幽灵触摸）
#       mute-touch.sh off  恢复触摸
#       mute-touch.sh st   查看状态
BB=/system/bin/busybox
BIN=/data/local/tmp/touchgrab
case "$1" in
  on)
    $BB pkill -f touchgrab 2>/dev/null; sleep 1
    ( $BIN /dev/input/event1 </dev/null >/data/local/tmp/touchgrab.log 2>&1 & )
    sleep 2
    $BB ps | $BB grep touchgrab | $BB grep -v grep
    echo "touch muted"
    ;;
  off)
    $BB pkill -f touchgrab 2>/dev/null; sleep 1
    echo "touch restored"
    ;;
  *)
    $BB ps | $BB grep touchgrab | $BB grep -v grep || echo "not running (touch active)"
    ;;
esac