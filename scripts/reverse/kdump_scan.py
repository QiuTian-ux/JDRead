# -*- coding: utf-8 -*-
"""内核内存快照 kdump.bin 扫描：
   目标——找出 KingRoot 留在内核里的痕迹（krfcommd 线程、驱动字符串、以及它暴露的接口）。
"""
import sys, os, re
sys.stdout.reconfigure(encoding="utf-8", errors="replace")

P = r"D:\jdread\archive\root-attempt-GLM\cve\kdump.bin"
size = os.path.getsize(P)
print("内核快照: %s  (%.1f MB)" % (os.path.basename(P), size / 1048576.0))

data = open(P, "rb").read()
print("读取完成，%d 字节" % len(data))

KEYS = ["krfcommd", "kingroot", "KingRoot", "kinguser", "supolicy", "ku.sud", "krperm",
        "krdem", "kr_guard", "k_worker", "kr_", "/dev/kinguser", "krsh", "iku", "onyx"]

print("\n=== ASCII 关键词命中 ===")
for k in KEYS:
    b = k.encode("utf-8")
    hits = []
    start = 0
    while True:
        i = data.find(b, start)
        if i < 0:
            break
        hits.append(i)
        start = i + 1
        if len(hits) >= 8:
            break
    if hits:
        print("  %-16s 命中 %s" % (k, ", ".join("0x%x" % h for h in hits)))
    else:
        print("  %-16s 无" % k)

print("\n=== 与 KingRoot 相关的完整字符串（含上下文）===")
pat = re.compile(rb"[\x20-\x7e]{5,}")
seen = set()
count = 0
for m in pat.finditer(data):
    s = m.group().decode("latin1")
    if any(x in s.lower() for x in ["krfcomm", "kingroot", "kinguser", "supolicy", "krperm"]):
        if s not in seen:
            seen.add(s)
            print("  0x%08x  %s" % (m.start(), s[:120]))
            count += 1
            if count > 40:
                print("  ...")
                break
print("（共 %d 条不同字符串）" % len(seen))

print("\n=== 中文/UTF-8 串里与 kr/king 相关的 ===")
pat2 = re.compile(rb"(?:[\xe4-\xe9][\x80-\xbf]{2}){2,}")
cnt = 0
for m in pat2.finditer(data):
    try:
        s = m.group().decode("utf-8")
    except Exception:
        continue
    if any(x in s for x in ["授权", "权限", "内核", "调试", "保活", "守护"]):
        print("  0x%08x  %s" % (m.start(), s[:60]))
        cnt += 1
        if cnt > 25:
            break
print("（%d 条）" % cnt)
