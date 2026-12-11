# -*- coding: utf-8 -*-
import sys, re, struct
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
d = open(p, "rb").read()
print("大小 %d 字节" % len(d))
# PE 头
if d[:2] == b"MZ":
    pe = struct.unpack_from("<I", d, 0x3c)[0]
    print("PE 签名: %r @0x%x  machine=0x%04x" % (d[pe:pe+4], pe, struct.unpack_from("<H", d, pe+4)[0]))
# 内嵌 zip/APK（PK\x03\x04）
pks = [m.start() for m in re.finditer(rb"PK\x03\x04", d)]
print("\n内嵌 PK(zip/APK) 位置数: %d" % len(pks))
for off in pks[:6]:
    print("   @0x%08x  %r" % (off, d[off:off+64]))
# 内嵌 PE
mzs = [m.start() for m in re.finditer(rb"MZ", d)]
print("\n内嵌 MZ 候选数: %d" % len(mzs))
# 关键字符串
print("\n=== 关键字符串 ===")
for k in [b"KingRoot", b"kingroot", b".apk", b"adb", b"su", b"towelroot", b"futex", b"cve", b"exploit", b"daemon", b"kr_", b"ku.sud", b"3.5", b"SuperSU"]:
    n = d.count(k)
    if n:
        print("  %-12s %d 次" % (k.decode(), n))
# 找 .apk 文件名
names = set(m.group(1) for m in re.finditer(rb"([A-Za-z0-9_\-\.]{3,40}\.apk)", d))
print("\n发现的 APK 文件名（前 20）:")
for n in list(names)[:20]:
    print("   %s" % n.decode("latin1"))
