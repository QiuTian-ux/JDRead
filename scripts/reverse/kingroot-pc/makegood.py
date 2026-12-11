# -*- coding: utf-8 -*-
import re, sys, struct, zlib, os
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
out = r"D:\jdread\reverse\kingroot-pc\good"
os.makedirs(out, exist_ok=True)
d = open(p, "rb").read()
want = {"su","assets/kd","assets/ktools","assets/supolicy","assets/ipme_44","assets/libtosprotection.armeabi-v7a.so","assets/lrqd","assets/lxy","assets/a2t","assets/toolbox","assets/k_ul","assets/ljl_44","assets/wod.jar","assets/tm"}
for off in [m.start() for m in re.finditer(rb"PK\x03\x04", d)]:
    try:
        ver, flags, method, mt, md_, crc, csz, usz, nlen, elen = struct.unpack_from("<HHHHHIIIHH", d, off + 4)
        name = d[off+30:off+30+nlen].decode("utf-8", "replace")
    except Exception: continue
    if name not in want: continue
    data_off = off + 30 + nlen + elen
    if method == 0:
        outp = d[data_off:data_off+usz]
    else:
        try:
            dc = zlib.decompressobj(-15)
            outp = dc.decompress(d[data_off:data_off+csz+128]) + dc.flush()
        except Exception as e:
            print("  ✗ %s: %r" % (name, e)); continue
    outp = outp[:usz]
    safe = name.replace("/", "_")
    open(os.path.join(out, safe), "wb").write(outp)
    print("  ✓ %-44s %d B" % (name, len(outp)))
