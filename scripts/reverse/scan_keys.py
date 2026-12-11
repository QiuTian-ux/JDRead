# -*- coding: utf-8 -*-
import zipfile, re, sys, os
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
APKS = [
    (r"D:\jdread\backup-pre-reflash-20261001\apkupdate-release-system.apk", "OTA App(apkupdate)"),
    (r"D:\jdread\backup-A-珍藏自用机-012031d4ee66a532\JDRead-release-system.apk", "京东阅读"),
    (r"D:\jdread\reverse\prodtest\ProductionTest-release.apk", "产测程序"),
]
# 43 字符 base64（32 字节密钥）或 22 字符 + ==（16 字节）
pat43 = re.compile(rb"(?<![A-Za-z0-9+/])[A-Za-z0-9+/]{43}(?![A-Za-z0-9+/=])")
pat22 = re.compile(rb"(?<![A-Za-z0-9+/])[A-Za-z0-9+/]{22}==(?![A-Za-z0-9+/=])")
for path, label in APKS:
    if not os.path.exists(path):
        print("!! 缺少", path); continue
    print("=" * 70)
    print("=== %s : %s ===" % (label, os.path.basename(path)))
    z = zipfile.ZipFile(path)
    total43, total22 = set(), set()
    for n in z.namelist():
        if n.endswith("/"):
            continue
        try:
            d = z.read(n)
        except Exception:
            continue
        for m in pat43.finditer(d):
            total43.add((m.group().decode(), n))
        for m in pat22.finditer(d):
            total22.add((m.group().decode(), n))
    print("  43 字符 base64 候选: %d" % len(total43))
    for s, n in sorted(total43)[:20]:
        print("     %s   [%s]" % (s, n))
    print("  22+== 候选: %d" % len(total22))
    for s, n in sorted(total22)[:6]:
        print("     %s   [%s]" % (s, n))
