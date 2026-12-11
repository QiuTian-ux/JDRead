#!/system/bin/sh
# 制造一次原生崩溃，触发被劫持的 debuggerd（以 root 运行）
sleep 300 &
P=$!
echo "target pid=$P" > /data/local/tmp/TRIG.log
kill -SEGV $P
echo "sent SIGSEGV" >> /data/local/tmp/TRIG.log