#!/system/bin/sh
# touchgrab 自恢复测试：抓取 → 验证 → 释放（不留改动）
BB=/system/bin/busybox
BIN=/data/local/tmp/touchgrab
LOG=/data/local/tmp/touchgrab.log

$BB pkill -f touchgrab 2>/dev/null
sleep 1

echo "BEFORE_MUTED_EVENTS="
$BB timeout -t 4 /system/bin/getevent -l /dev/input/event1 2>&1 | $BB wc -l

# 关键：用子 shell + stdin/stdout 重定向，彻底脱离 adb 会话（否则 adb shell 会挂住）
( $BIN /dev/input/event1 </dev/null >$LOG 2>&1 & )
sleep 3

echo "PROC="
$BB ps | $BB grep touchgrab | $BB grep -v grep

echo "AFTER_MUTED_EVENTS="
$BB timeout -t 4 /system/bin/getevent -l /dev/input/event1 2>&1 | $BB wc -l

echo "LOG="
$BB cat $LOG 2>/dev/null

echo "=== 释放 ==="
$BB pkill -f touchgrab 2>/dev/null
sleep 2
$BB ps | $BB grep touchgrab | $BB grep -v grep
echo "RELEASED_OK"
