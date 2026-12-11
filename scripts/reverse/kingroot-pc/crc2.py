# -*- coding: utf-8 -*-
import re, sys, struct, zlib, os
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
d = open(p, "rb").read()
locals_ = [m.start() for m in re.finditer(rb"PK\x03\x04", d)]
print("按 usz 截断后再校验 CRC：")
okn = badn = 0
for off in locals_:
    try:
        ver, flags, method, mt, md_, crc, csz, usz, nlen, elen = struct.unpack_from("<HHHHHIIIHH", d, off + 4)
        name = d[off+30:off+30+nlen].decode("utf-8", "replace")
    except Exception:
        continue
    data_off = off + 30 + nlen + elen
    if method == 0:
        outp = d[data_off:data_off+usz]
    else:
        try:
            dc = zlib.decompressobj(-15)
            outp = dc.decompress(d[data_off:data_off+csz+128]) + dc.flush()
        except Exception:
            print("  ✗ %-42s 解压异常" % name[:42]); badn += 1; continue
    if len(outp) > usz:
        outp = outp[:usz]
    c = zlib.crc32(outp) & 0xffffffff
    if c == crc and len(outp) == usz:
        okn += 1
    else:
        badn += 1
        print("  %-42s out=%-7d usz=%-7d CRC %s" % (name[:42], len(outp), usz, "OK" if c == crc else "不符"))
print("\n结果：CRC 匹配 %d 条 / 不符 %d 条" % (okn, badn))
