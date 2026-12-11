#!/system/bin/sh
echo "=== IDENTITY ==="
id
getprop ro.build.type
getprop ro.build.display.id
getprop ro.build.date
echo "=== ROOT FILES ==="
ls -l /system/xbin/su /system/xbin/ku.sud /system/bin/.krsh 2>&1
echo "=== KINGROOT APP ==="
pm list packages | grep -i kingroot
ls -l /data/app/ 2>/dev/null | grep -i king
echo "=== PROCESSES ==="
ps | grep -E "kd|ku.sud|kinguser|touchgrab|mute-watchdog" | grep -v grep
echo "=== TOUCH MUTE ==="
timeout -t 3 /system/bin/getevent -l /dev/input/event1 2>&1 | wc -l
echo "=== USER DATA ==="
ls -l /sdcard/.gdos/ 2>&1 | head -6
echo "=== BUILD.PROP BACKUP ==="
ls -l /system/build.prop.dshbak 2>&1