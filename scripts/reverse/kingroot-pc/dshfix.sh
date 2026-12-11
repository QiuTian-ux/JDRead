#!/system/bin/sh
# DSH 自救脚本：由被劫持的 debuggerd（root）执行
exec >>/data/local/tmp/DSHFIX.log 2>&1
echo "=== DSH fix start: $(date) uid=$(id) ==="
ls -ld /data/data/com.kingroot.kinguser
rm -rf /data/data/com.kingroot.kinguser
echo "rm result: $?"
ls -ld /data/data/com.kingroot.kinguser 2>&1
echo "=== done ==="