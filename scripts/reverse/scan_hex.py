# -*- coding: utf-8 -*-
import zipfile, re, sys, os
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
APKS = [
    (r"D:\jdread\backup-pre-reflash-20261001\apkupdate-release-system.apk", "OTA App"),
    (r"D:\jdread\backup-A-珍藏自用机-012031d4ee66a532\JDRead-release-system.apk", "京东阅读"),
]
hexpat = re.compile(rb"(?<![0-9A-Fa-f])[0-9A-Fa-f]{64}(?![0-9A-Fa-f])")
print("=== 在所有 APK 文件里找 64 位十六进制串（=32字节密钥）===")
for path, label in APKS:
    if not os.path.exists(path):
        continue
    z = zipfile.ZipFile(path)
    hits = {}
    for n in z.namelist():
        if n.endswith("/"):
            continue
        try:
            d = z.read(n)
        except Exception:
            continue
        for m in hexpat.finditer(d):
            s = m.group().decode().upper()
            hits.setdefault(s, set()).add(n)
    print("  [%s] 候选 %d 个" % (label, len(hits)))
    for s, files in list(hits.items())[:15]:
        print("     %s   %s" % (s, list(files)[:2]))
