# -*- coding: utf-8 -*-
import csv, sys, os
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
from Crypto.Cipher import AES

UPX = r"D:\jdread\backup-A-珍藏自用机-012031d4ee66a532\firmware\update.upx"
CSV = r"D:\jdread\reverse\upx-decrypt\BooxKeys.csv"

head = open(UPX, "rb").read(4096)
print("update.upx 前 4KB 已读入，共 %d 字节" % len(head))
rows = list(csv.reader(open(CSV, encoding="utf-8")))
print("密钥表 %d 行（含表头）" % len(rows))
print("\n=== 用全部密钥试解前 4KB（成功标志：明文以 PK\\x03\\x04 开头）===")
ok = []
for r in rows[1:]:
    if len(r) < 4:
        continue
    name, model, keyhex, ivhex = r[0], r[1], r[2], r[3]
    try:
        key = bytes.fromhex(keyhex)
        iv = bytes.fromhex(ivhex)
        if len(key) not in (16, 24, 32):
            continue
        c = AES.new(key, AES.MODE_CFB, iv=iv, segment_size=128)
        out = c.decrypt(head)
    except Exception:
        continue
    if out[:4] == b"PK\x03\x04":
        ok.append((name, model, keyhex, ivhex))
        print("  ★★★ 命中！model=%s  key=%s  iv=%s" % (model, keyhex, ivhex))
    elif out[:2] == b"PK":
        print("  ? 接近：%s -> %r" % (model, out[:8]))
if not ok:
    print("  110 把密钥全部不匹配 ✗")
else:
    print("\n共 %d 把密钥可用" % len(ok))
