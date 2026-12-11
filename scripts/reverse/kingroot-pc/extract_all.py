# -*- coding: utf-8 -*-
import re, sys, os, struct, zlib, hashlib
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
out = r"D:\jdread\reverse\kingroot-pc\entries"
d = open(p, "rb").read()
locals_ = [m.start() for m in re.finditer(rb"PK\x03\x04", d)]
n_ok = 0
for off in locals_:
    try:
        ver, flags, method, mt, md_, crc, csz, usz, nlen, elen = struct.unpack_from("<HHHHHIIIHH", d, off + 4)
        name = d[off+30:off+30+nlen].decode("utf-8", "replace")
        data_off = off + 30 + nlen + elen
        raw = d[data_off:data_off+csz]
        if method == 8:
            raw = zlib.decompressobj(-15).decompress(raw)
    except Exception:
        continue
    safe = name.replace("/", "_").replace("\\", "_")
    if not safe:
        continue
    open(os.path.join(out, safe), "wb").write(raw)
    n_ok += 1
print("导出条目 %d 个 -> %s" % (n_ok, out))
print()
print("=== 关键文件 ===")
for n in ["su", "assets_kd", "assets_ktools", "assets_supolicy", "assets_ipme_44", "assets_ipme64_50", "assets_ljl_44", "assets_toolbox", "assets_a2t", "assets_k_ul", "assets_wod.jar"]:
    fp = os.path.join(out, n)
    if os.path.exists(fp):
        b = open(fp, "rb").read()
        kind = "ELF" if b[:4] == b"\x7fELF" else ("ZIP" if b[:4] == b"PK\x03\x04" else ("dex" if b[:4]==b"dex\n" else "?"))
        mach = ""
        if kind == "ELF":
            mach = " machine=%d" % struct.unpack_from("<H", b, 18)[0]
        print("  %-24s %8d B  %s%s  md5=%s" % (n, len(b), kind, mach, hashlib.md5(b).hexdigest()))
print()
print("=== 配置文件内容 ===")
for n in ["assets_ku.conf", "assets_kup.conf", "assets_config.properties", "assets_chr.conf", "assets_kutx.conf"]:
    fp = os.path.join(out, n)
    if os.path.exists(fp) and os.path.getsize(fp) < 6000:
        print("--- %s ---" % n)
        print(open(fp, "rb").read().decode("utf-8", "replace")[:1200])
        print()
