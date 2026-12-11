# -*- coding: utf-8 -*-
import re, sys
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
d = open(r"D:\jdread\reverse\kingroot-pc\krsh.bin", "rb").read()
print(".krsh %d 字节, 魔数 %r" % (len(d), d[:8]))
pat = re.compile(rb"[\x20-\x7e]{5,200}")
seen, uniq = set(), []
for m in pat.finditer(d):
    s = m.group().decode("latin1")
    if s not in seen:
        seen.add(s); uniq.append(s)
print("唯一字符串 %d\n" % len(uniq))
def show(t, rx, lim=28):
    print("=== %s ===" % t)
    n = 0
    for s in uniq:
        if re.search(rx, s):
            print("  %s" % s[:180]); n += 1
            if n >= lim: break
    if n == 0: print("  （无）")
show("脚本/命令路径", r"/data/local/tmp|\.sh\b|\.txt\b|/system/|/data/")
show("debuggerd 与触发", r"debuggerd|crash|tombstone|SIGSEGV|/proc/\d|socket")
show("执行与权限", r"kr_cat|kr_set_perm|chmod|chown|mount|toolbox|krdem|ku\.sud|setenforce")
