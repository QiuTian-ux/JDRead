# -*- coding: utf-8 -*-
import os, sys, re, struct, zipfile
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
d = r"D:\jdread\reverse\kingroot-pc\entries"
print("=== 全部条目的类型 ===")
for n in sorted(os.listdir(d)):
    fp = os.path.join(d, n)
    if not os.path.isfile(fp):
        continue
    b = open(fp, "rb").read()
    kind = "?"
    extra = ""
    if b[:4] == b"\x7fELF":
        kind = "ELF"
        extra = " class=%d machine=%d type=%d" % (b[4], struct.unpack_from("<H", b, 18)[0], struct.unpack_from("<H", b, 16)[0])
    elif b[:4] == b"PK\x03\x04":
        kind = "ZIP"; 
        try:
            z = zipfile.ZipFile(fp); extra = " entries=%d %s" % (len(z.namelist()), z.namelist()[:4])
        except Exception: pass
    elif b[:4] == b"dex\n":
        kind = "DEX"
    print("  %-42s %8d B  %s%s" % (n, len(b), kind, extra))

print("\n=== 可能被注入的 .so / 载荷：导出函数名 ===")
pat = re.compile(rb"[A-Za-z_][A-Za-z0-9_]{4,40}")
for name in ["assets_lrqd", "assets_lrqd-v7", "assets_lxy", "assets_jsapi", "libtosprotection.armeabi-v7a.so", "assets_libtosprotection.armeabi-v7a.so"]:
    fp = os.path.join(d, name)
    if not os.path.exists(fp):
        # 可能文件名被改写过
        cands = [x for x in os.listdir(d) if name.split("/")[-1][:12] in x]
        if not cands: continue
        fp = os.path.join(d, cands[0]); name = cands[0]
    b = open(fp, "rb").read()
    print("\n--- %s (%d B) ---" % (name, len(b)))
    if b[:4] == b"\x7fELF":
        print("  ELF machine=%d type=%d" % (struct.unpack_from("<H", b, 18)[0], struct.unpack_from("<H", b, 16)[0]))
    ss = []
    seen = set()
    for m in pat.finditer(b):
        s = m.group().decode()
        if s not in seen:
            seen.add(s); ss.append(s)
    key = [s for s in ss if re.search(r"^(main|init|start|inject|entry|run|load|hook|payload|kr_|ku_|king|root|su_|_init|JNI|Java_)", s) or re.search(r"(init|inject|payload|entry|hook|root|king)", s, re.I)]
    print("  候选入口/关键符号（前 18）: " + ", ".join(key[:18]))
