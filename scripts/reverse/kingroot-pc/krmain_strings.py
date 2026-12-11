# -*- coding: utf-8 -*-
import re, sys
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"C:\Users\Cwl\AppData\Roaming\KingRoot\3.5.0\root\root_1_1486353286_000000_1_bat2exe\krmain"
d = open(p, "rb").read()
print("krmain %d 字节" % len(d))
pat = re.compile(rb"[\x20-\x7e]{4,180}")
seen, uniq = set(), []
for m in pat.finditer(d):
    s = m.group().decode("latin1")
    if s not in seen:
        seen.add(s); uniq.append(s)
print("唯一字符串 %d 条\n" % len(uniq))
def show(t, rx, lim=30):
    print("=== %s ===" % t)
    n = 0
    for s in uniq:
        if re.search(rx, s):
            print("  %s" % s[:170]); n += 1
            if n >= lim: break
    if n == 0: print("  （无）")
show("设备侧路径与载荷", r"/data/local/tmp|/system/|krcert|krmain|kinguser|\.jar|\.apk|\bsu\b|toolbox")
show("adb 与命令模板", r"adb |shell |push |pull |chmod|chown|install|exec |%s|%d %s")
show("提权/漏洞相关", r"exploit|root|cve|inject|/dev/|socket|zygote|ptrace|mem")
