# -*- coding: utf-8 -*-
import re, sys, struct, zlib, os, hashlib
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
out_dir = r"D:\jdread\reverse\kingroot-pc\entries3"
os.makedirs(out_dir, exist_ok=True)
d = open(p, "rb").read()
locals_ = [m.start() for m in re.finditer(rb"PK\x03\x04", d)]
good = bad = 0
extracted = []
for off in locals_:
    try:
        ver, flags, method, mt, md_, crc, csz, usz, nlen, elen = struct.unpack_from("<HHHHHIIIHH", d, off + 4)
        name = d[off+30:off+30+nlen].decode("utf-8", "replace")
    except Exception:
        continue
    data_off = off + 30 + nlen + elen
    outp = None
    if method == 0:
        # 存储：长度不可信，用 usz 试
        outp = d[data_off:data_off+usz]
    else:
        try:
            dc = zlib.decompressobj(-15)
            outp = dc.decompress(d[data_off:data_off+csz+64]) + dc.flush()
            if not dc.eof:
                outp = None
        except Exception:
            outp = None
    if outp is None:
        bad += 1; print("  ✗ %-44s 解压失败" % name[:44]); continue
    c = zlib.crc32(outp) & 0xffffffff
    okc = (c == crc)
    if okc:
        good += 1
    else:
        bad += 1
    if name.startswith("assets/") or name in ("su",):
        safe = name.replace("/", "_")
        open(os.path.join(out_dir, safe), "wb").write(outp)
        extracted.append((name, len(outp), usz, okc))
    if not okc and name.startswith("assets/"):
        print("  %-44s out=%-7d usz=%-7d CRC %s" % (name[:44], len(outp), usz, "OK ✓" if okc else "不符 ✗"))
print("\n校验：CRC 匹配 %d 条 / 不匹配 %d 条" % (good, bad))
print("\n=== 关键文件 ===")
for name, ln, usz, okc in extracted:
    if any(k in name for k in ("libtosprotection.armeabi", "ipme_44", "su", "kd", "ktools", "supolicy", "lrqd", "lxy", "wod.jar", "a2t", "toolbox")):
        print("  %-44s %-7d B  usz=%-7d CRC %s" % (name[:44], ln, usz, "OK ✓" if okc else "不符 ✗"))
