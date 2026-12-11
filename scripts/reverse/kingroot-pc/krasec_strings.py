# -*- coding: utf-8 -*-
import re, sys
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"C:\Users\Cwl\AppData\Roaming\KingRoot\3.5.0\root\root_1_1446539077_001_1\kr_asec"
d = open(p, "rb").read()
print("kr_asec %d 字节" % len(d))
# 找脚本片段
for kw in [b"pc-direct-root", b"kinguser.apk", b"/system/app", b"mount -o", b"chmod 6755", b"pm install", b"install -r"]:
    idxs = [m.start() for m in re.finditer(re.escape(kw), d)]
    print("  %-20s 出现 %d 次" % (kw.decode(), len(idxs)))
# 抽可读文本里像 shell 脚本的段落
pat = re.compile(rb"[\x20-\x7e\t\n]{40,4000}")
hits = 0
for m in pat.finditer(d):
    s = m.group().decode("latin1")
    if re.search(r"(^|\n)\s*(mount|chmod|cp |mv |rm |pm |am |insmod|dd |echo)", s) and len(s) > 80:
        print("\n--- 脚本片段 @0x%x ---" % m.start())
        print(s[:1500])
        hits += 1
        if hits >= 3: break
print("\n命中脚本片段: %d" % hits)
