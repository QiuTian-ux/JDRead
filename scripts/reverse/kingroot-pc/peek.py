# -*- coding: utf-8 -*-
import re, sys, os
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
d = r"D:\jdread\reverse\kingroot-pc\entries"
pat = re.compile(rb"[\x20-\x7e]{5,}")
for name in ["assets_ipme_44", "assets_ljl_44", "assets_toolbox", "assets_a2t", "assets_k_ul"]:
    fp = os.path.join(d, name)
    if not os.path.exists(fp):
        continue
    b = open(fp, "rb").read()
    print("=" * 66)
    print("%s  (%d B)" % (name, len(b)))
    # ELF 头
    if b[:4] == b"\x7fELF":
        print("  ELF class=%d  machine=%d  type=%d" % (b[4], int.from_bytes(b[18:20],'little'), int.from_bytes(b[16:18],'little')))
    ss = [m.group().decode("latin1") for m in pat.finditer(b)]
    seen, out = set(), []
    for s in ss:
        if s not in seen:
            seen.add(s); out.append(s)
    # 优先显示有意义的关键词
    key = [s for s in out if re.search(r"cve|exploit|root|su\b|sh\b|/system|/data|mount|chmod|uid|gid|cap|socket|kingroot|ku\.|pid|mmap|futex|perf|ashmem|/proc|ptmx|open|write", s, re.I)]
    print("  --- 有意义字符串（前 25）---")
    for s in key[:25]:
        print("    %s" % s[:110])
