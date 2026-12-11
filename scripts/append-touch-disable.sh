# ---- DSH 追加：开机自动禁用触摸（不改动原 ku.sud 保活逻辑）----
(
  echo "touch-disable: start $(date)" >> /data/local/tmp/touch_disable.log
  n=0
  while [ ! -c /dev/input/event1 ] && [ $n -lt 60 ]; do
    sleep 1
    n=$((n+1))
  done
  sleep 5
  chmod 000 /dev/input/event1
  echo "touch-disable: chmod done $(date)" >> /data/local/tmp/touch_disable.log
  ls -l /dev/input >> /data/local/tmp/touch_disable.log 2>&1
) &
