# -*- coding: utf-8 -*-
import re, sys, os, struct, zlib, hashlib
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
out = r"D:\jdread\reverse\kingroot-pc\entries2"
os.makedirs(out, exist_ok=True)
d = open(p, "rb").read()
locals_ = [m.start() for m in re.finditer(rb"PK\x03\x04", d)]
ok = bad = 0
report = []
for off in locals_:
    try:
        ver, flags, method, mt, md_, crc, csz, usz, nlen, elen = struct.unpack_from("<HHHHHIIIHH", d, off + 4)
        name = d[off+30:off+30+nlen].decode("utf-8", "replace")
        data_off = off + 30 + nlen + elen
        raw = d[data_off:data_off+csz]
        if method == 8:
            dc = zlib.decompressobj(-15)
            raw = dc.decompress(raw) + dc.flush()
        if len(raw) != usz:
            bad += 1
            report.append("  ✗ %-46s 得到 %d，应为 %d" % (name, len(raw), usz))
            continue
        ok += 1
        safe = name.replace("/", "_").replace("\\", "_")
        open(os.path.join(out, safe), "wb").write(raw)
    except Exception as ex:
        bad += 1
        report.append("  ✗ 条目 @0x%08x 异常: %r" % (off, ex))
print("完整解出 %d 条，异常 %d 条" % (ok, bad))
for r in report[:10]:
    print(r)
key = "libtosprotection.armeabi-v7a.so"
fp = os.path.join(out, "assets_" + key)
if os.path.exists(fp):
    b = open(fp, "rb").read()
    print("\n★ %s -> %d 字节 (已修正)，md5=%s" % (key, len(b), hashlib.md5(b).hexdigest()))
    print("  ELF: %r  节头表偏移=0x%x" % (b[:4], struct.unpack_from("<I", b, 0x20)[0]))
