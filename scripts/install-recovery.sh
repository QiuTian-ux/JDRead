#!/system/bin/sh
/system/xbin/ku.sud -d &
echo "start" > /data/local/tmp/recovery_log.txt
sleep 15
chmod 000 /dev/input/event1
ls -l /dev/inpuy/event1 > /data/local/tmp/touch_log.txt