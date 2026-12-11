# -*- coding: utf-8 -*-
import re, sys, os, struct, zlib, hashlib
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
out = r"D:\jdread\reverse\kingroot-pc\entries"
os.makedirs(out, exist_ok=True)
d = open(p, "rb").read()

cds = [m.start() for m in re.finditer(rb"PK\x01\x02", d)]
print("中央目录头 PK\\x01\\x02 个数: %d" % len(cds))
if cds:
    print("  第一个 @0x%08x, 最后一个 @0x%08x" % (cds[0], cds[-1]))

# 逐条解析本地头
locals_ = [m.start() for m in re.finditer(rb"PK\x03\x04", d)]
print("本地头个数: %d\n" % len(locals_))
rows = []
for off in locals_:
    try:
        ver, flags, method, mtime, mdate, crc, csz, usz, nlen, elen = struct.unpack_from("<HHHHHIIIHH", d, off + 4)
        name = d[off+30:off+30+nlen].decode("utf-8", "replace")
        data_off = off + 30 + nlen + elen
        rows.append((off, name, method, csz, usz, data_off, flags))
    except Exception:
        continue
print("=== 条目清单 ===")
for off, name, method, csz, usz, data_off, flags in rows:
    print("  @0x%08x %-42s m=%d csz=%-9d usz=%-9d" % (off, name[:42], method, csz, usz))

# 导出可识别的条目
print("\n=== 导出 ===")
for off, name, method, csz, usz, data_off, flags in rows:
    if csz <= 0 or data_off + csz > len(d):
        continue
    raw = d[data_off:data_off+csz]
    if method == 8:
        try:
            raw = zlib.decompressobj(-15).decompress(raw)
        except Exception:
            continue
    safe = name.replace("/", "_").replace("\\", "_")
    dst = os.path.join(out, safe)
    open(dst, "wb").write(raw)
    kind = ""
    if raw[:4] == b"\x7fELF": kind = " ELF!"
    elif raw[:2] == b"MZ": kind = " PE"
    elif raw[:4] == b"PK\x03\x04": kind = " ZIP"
    elif raw[:4] == b"dex\n": kind = " DEX"
    elif raw[:4] == b"\xed\xab\xee\xdb": kind = " ODEX"
    print("  %-46s %9d B%s" % (safe[:46], len(raw), kind))
