# -*- coding: utf-8 -*-
import sys, os, math, re, collections
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
P = r"D:\jdread\archive\root-attempt-GLM\cve\kdump.bin"
d = open(P, "rb").read()
print("大小 %d 字节" % len(d))
# 1) 全零比例
z = d.count(b"\x00")
print("零字节: %d (%.1f%%)" % (z, 100.0*z/len(d)))
# 2) 熵
cnt = collections.Counter(d[:2000000])
e = 0.0
for c in cnt.values():
    p = c/2000000.0
    e -= p*math.log(p,2)
print("前 2MB 熵: %.3f" % e)
# 3) 有什么可读串（最常见的 30 个）
pat = re.compile(rb"[\x20-\x7e]{6,}")
strs = collections.Counter()
for m in pat.finditer(d):
    strs[m.group().decode("latin1")] += 1
print("\n=== 出现最多的可读串（前 25）===")
for s, c in strs.most_common(25):
    print("  %5d  %s" % (c, s[:90]))
print("\n总可读串种类: %d" % len(strs))
# 4) 找内核标志串
print("\n=== 关键内核标志 ===")
for k in [b"Linux version", b"kthreadd", b"init_task", b"binder", b"init.rc", b"Android", b"armv7", b"futex", b"ashmem"]:
    print("  %-16s %d 次" % (k.decode(), d.count(k)))
