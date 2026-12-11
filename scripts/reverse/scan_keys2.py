# -*- coding: utf-8 -*-
import zipfile, re, sys, os
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
APKS = [
    (r"D:\jdread\backup-pre-reflash-20261001\apkupdate-release-system.apk", "OTA App(apkupdate)"),
    (r"D:\jdread\backup-A-珍藏自用机-012031d4ee66a532\JDRead-release-system.apk", "京东阅读"),
    (r"D:\jdread\reverse\prodtest\ProductionTest-release.apk", "产测程序"),
]
pat = re.compile(rb"(?<![A-Za-z0-9+/])[A-Za-z0-9+/]{43}(?![A-Za-z0-9+/=])")

def good(s):
    t = s.decode()
    if any(t.startswith(p) for p in ("Landroid", "Ljava", "Lcom", "Lkotlin", "Lokhttp", "Lorg", "Lio", "Lbolts", "Lpub", "Lretrofit")):
        return False
    if "." in t or "/" in t and t.count("/") > 2:
        return False
    hasU = any(c.isupper() for c in t)
    hasL = any(c.islower() for c in t)
    hasD = any(c.isdigit() for c in t)
    return hasU and hasL and hasD

for path, label in APKS:
    if not os.path.exists(path):
        continue
    print("=" * 72)
    print("=== %s ===" % label)
    z = zipfile.ZipFile(path)
    for n in z.namelist():
        if not (n.endswith("resources.arsc") or "values" in n or n.endswith(".xml")):
            continue
        try:
            d = z.read(n)
        except Exception:
            continue
        hits = sorted(set(m.group() for m in pat.finditer(d)))
        cand = [h for h in hits if good(h)]
        if cand:
            print("  [%s] 候选 %d 个：" % (n, len(cand)))
            for c in cand[:20]:
                print("     %s" % c.decode())
