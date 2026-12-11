# -*- coding: utf-8 -*-
import re, sys
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
d = open(p, "rb").read()
pat = re.compile(rb"[\x20-\x7e]{4,200}")
ss = [m.group().decode("latin1") for m in pat.finditer(d)]
seen, uniq = set(), []
for s in ss:
    if s not in seen:
        seen.add(s); uniq.append(s)
print("唯一字符串 %d 条" % len(uniq))

def show(title, rx, limit=25):
    print("\n=== %s ===" % title)
    n = 0
    for s in uniq:
        if re.search(rx, s):
            print("  %s" % s[:190]); n += 1
            if n >= limit: break
    if n == 0: print("  （无）")

show("含 ipme / 注入相关", r"ipme|inject|zygote|mInitialApplication|tosprotection")
show("含 /data/local/tmp 或推文件", r"/data/local/tmp|push|chmod|chown")
show("含 su / root 安装", r"kinguser|ku\.sud|supolicy|/system/xbin|/system/bin/kd|\bsu\b.*(chmod|cp|mv|install)|install -")
show("含 adb 调用", r"adb\s|adb\.exe|shell |devices|wait-for")
show("含命令行模板（%s/%d）", r"%.*%.*%|Usage|\-\-")
