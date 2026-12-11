# -*- coding: utf-8 -*-
import re, sys, struct, zlib, os
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
d = open(p, "rb").read()
locals_ = [m.start() for m in re.finditer(rb"PK\x03\x04", d)]
print("本地头 %d 个；逐个 CRC 校验：" % len(locals_))
good = bad = 0
for off in locals_:
    try:
        ver, flags, method, mt, md_, crc, csz, usz, nlen, elen = struct.unpack_from("<HHHHHIIIHH", d, off + 4)
        name = d[off+30:off+30+nlen].decode("utf-8", "replace")
    except Exception:
        continue
    data_off = off + 30 + nlen + elen
    raw = d[data_off:data_off+csz]
    out = None
    if method == 0:
        out = raw
    else:
        try:
            dc = zlib.decompressobj(-15)
            out = dc.decompress(raw) + dc.flush()
        except Exception as ex:
            out = None
    status = "?"
    if out is not None:
        c = zlib.crc32(out) & 0xffffffff
        if c == crc and len(out) == usz:
            status = "OK"; good += 1
        else:
            status = "CRC不符(out=%d usz=%d crc=%08x got=%08x)" % (len(out), usz, crc, c); bad += 1
    else:
        status = "解压失败"; bad += 1
    if status != "OK":
        print("  %-44s m=%d csz=%-7d usz=%-7d %s" % (name[:44], method, csz, usz, status))
print("\nCRC 完全匹配: %d 条；不匹配/失败: %d 条" % (good, bad))
