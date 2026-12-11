# -*- coding: utf-8 -*-
import csv, glob, sys, os
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
from Crypto.Cipher import AES
UPX = r"D:\jdread\backup-A-珍藏自用机-012031d4ee66a532\firmware\update.upx"
head = open(UPX, "rb").read(4096)
files = [r"D:\jdread\reverse\upx-decrypt\BooxKeys.csv"] + sorted(glob.glob(r"D:\jdread\reverse\upx-decrypt\keys-fork*.csv"))
seen = set()
ok = []
total = 0
for f in files:
    try:
        rows = list(csv.reader(open(f, encoding="utf-8", errors="replace")))
    except Exception as e:
        print("  读取失败", f, e); continue
    print("  %s : %d 行" % (os.path.basename(f), len(rows)-1))
    for r in rows[1:]:
        if len(r) < 4:
            continue
        keyhex, ivhex = r[2].strip(), r[3].strip()
        if (keyhex, ivhex) in seen:
            continue
        seen.add((keyhex, ivhex))
        total += 1
        try:
            key = bytes.fromhex(keyhex); iv = bytes.fromhex(ivhex)
            if len(key) not in (16,24,32): continue
            out = AES.new(key, AES.MODE_CFB, iv=iv, segment_size=128).decrypt(head)
        except Exception:
            continue
        if out[:4] == b"PK\x03\x04":
            ok.append((r[0], r[1], keyhex, ivhex))
            print("  ★★★ 命中: %s / %s  key=%s iv=%s" % (r[0], r[1], keyhex, ivhex))
print("\n共测试 %d 把唯一密钥；命中 %d 把" % (total, len(ok)))
