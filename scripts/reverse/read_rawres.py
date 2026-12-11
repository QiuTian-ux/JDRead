# -*- coding: utf-8 -*-
import zipfile, sys, re, json
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
z = zipfile.ZipFile(r"D:\jdread\reverse\framework-res.apk")
raws = [n for n in z.namelist() if n.startswith("res/raw")]
print("res/raw 条目 %d 个：" % len(raws))
for n in raws[:40]:
    print("   %-50s %d B" % (n, z.getinfo(n).file_size))
print()
for n in raws:
    d = z.read(n)
    try:
        s = d.decode("utf-8")
    except Exception:
        continue
    if "white" in s.lower() or "install" in s.lower() or "onyx" in s.lower():
        print("=== 候选: %s ===" % n)
        print(s[:3000])
        print()
