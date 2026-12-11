#!/system/bin/sh
# 看门狗：touchgrab 被杀就立刻拉起来
while true; do
  /data/local/tmp/touchgrab /dev/input/event1
  sleep 1
done