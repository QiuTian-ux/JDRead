# -*- coding: utf-8 -*-
import re, sys, os, io, zipfile, hashlib, struct
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\kr-342398.exe"
out = r"D:\jdread\reverse\kingroot-pc\extracted"
os.makedirs(out, exist_ok=True)
d = open(p, "rb").read()
print("EXE %d 字节" % len(d))

# 所有 EOCD（zip 尾）位置
eocds = [m.start() for m in re.finditer(rb"PK\x05\x06", d)]
print("EOCD 候选 %d 个" % len(eocds))

# 所有 PK\x03\x04（local file header）
locals_ = [m.start() for m in re.finditer(rb"PK\x03\x04", d)]
print("PK\\x03\\x04 候选 %d 个\n" % len(locals_))

found = []
for start in locals_:
    for eocd in eocds:
        if eocd < start:
            continue
        try:
            clen = struct.unpack_from("<H", d, eocd + 20)[0]
        except Exception:
            continue
        end = eocd + 22 + clen
        if end > len(d) or end - start < 200:
            continue
        blob = d[start:end]
        try:
            z = zipfile.ZipFile(io.BytesIO(blob))
            names = z.namelist()
        except Exception:
            continue
        has_manifest = any(n == "AndroidManifest.xml" for n in names)
        if has_manifest or len(names) > 3:
            found.append((start, end, len(blob), names, blob))
        break

print("=== 有效 zip 段 %d 个 ===" % len(found))
for i, (s, e, n, names, blob) in enumerate(found):
    is_apk = any(x == "AndroidManifest.xml" for x in names)
    md5 = hashlib.md5(blob).hexdigest()
    print("\n[%d] 0x%08x-0x%08x  %d B (%.2f MB)  md5=%s  %s" % (i, s, e, n, n/1048576.0, md5, "★APK" if is_apk else "zip"))
    print("    条目 %d 个，前 12：%s" % (len(names), ", ".join(names[:12])))
    tag = "apk" if is_apk else "zip"
    dst = os.path.join(out, "%s-%08x.%s" % (tag, s, "apk" if is_apk else "zip"))
    open(dst, "wb").write(blob)
    print("    -> %s" % dst)
