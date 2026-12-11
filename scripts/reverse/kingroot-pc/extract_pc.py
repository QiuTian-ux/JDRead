# -*- coding: utf-8 -*-
import zipfile, sys, os, hashlib
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
out = r"D:\jdread\reverse\kingroot-pc\extracted"
os.makedirs(out, exist_ok=True)
try:
    z = zipfile.ZipFile(p)
    names = z.namelist()
    print("★ EXE 本身就是可解析的 zip，共 %d 个条目" % len(names))
    apks = [n for n in names if n.lower().endswith(".apk")]
    others = [n for n in names if not n.lower().endswith(".apk")]
    print("\n=== APK 文件 ===")
    for n in apks:
        info = z.getinfo(n)
        print("  %-40s %10d B" % (n, info.file_size))
        dst = os.path.join(out, os.path.basename(n))
        with z.open(n) as f, open(dst, "wb") as g:
            g.write(f.read())
        print("     -> 已导出 %s  md5=%s" % (dst, hashlib.md5(open(dst,"rb").read()).hexdigest()))
    print("\n=== 其它条目（前 40）===")
    for n in others[:40]:
        print("  %-50s %10d B" % (n, z.getinfo(n).file_size))
except Exception as e:
    print("作为 zip 打开失败: %r" % e)
