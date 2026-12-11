# -*- coding: utf-8 -*-
import zipfile, sys
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
z = zipfile.ZipFile(r"D:\jdread\reverse\framework-res.apk")
for n in ["res/raw/jdread.json", "res/raw/ce_onyx.json", "res/raw/onyx.json"]:
    print("=== %s ===" % n)
    print(z.read(n).decode("utf-8", "replace")[:1500])
    print()
