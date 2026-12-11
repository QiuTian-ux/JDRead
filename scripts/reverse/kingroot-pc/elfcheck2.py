# -*- coding: utf-8 -*-
import struct, sys, os
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
for fp in [r"D:\jdread\reverse\kingroot-pc\entries3\assets_libtosprotection.armeabi-v7a.so"]:
    d = open(fp, "rb").read()
    print("%s  %d 字节" % (os.path.basename(fp), len(d)))
    print("  魔数: %r" % d[:4])
    if d[:4] != b"\x7fELF":
        print("  不是 ELF"); continue
    e_shoff = struct.unpack_from("<I", d, 0x20)[0]
    e_shentsize = struct.unpack_from("<H", d, 0x2E)[0]
    e_shnum = struct.unpack_from("<H", d, 0x30)[0]
    e_shstrndx = struct.unpack_from("<H", d, 0x32)[0]
    print("  节头表 off=0x%x size=%d num=%d strndx=%d" % (e_shoff, e_shentsize, e_shnum, e_shstrndx))
    need = e_shoff + e_shentsize * e_shnum
    print("  需要到 0x%x (%d)，文件 %d -> %s" % (need, need, len(d), "完整 ✓" if need <= len(d) else "仍缺 %d 字节 ✗" % (need - len(d))))
    if need > len(d):
        continue
    def sh(i):
        o = e_shoff + i * e_shentsize
        return struct.unpack_from("<IIIIIIIIII", d, o)
    shstr = sh(e_shstrndx)
    sd = d[shstr[4]:shstr[4]+shstr[5]]
    def nm(off):
        e = sd.index(b"\0", off); return sd[off:e].decode()
    secs = {nm(sh(i)[0]): sh(i) for i in range(e_shnum)}
    print("  节: %s" % ", ".join(sorted(secs.keys())))
    sym = secs.get(".dynsym"); st = secs.get(".dynstr")
    if sym and st:
        data = d[sym[4]:sym[4]+sym[5]]; sdata = d[st[4]:st[4]+st[5]]
        print("  .dynsym 条目 %d:" % (sym[5]//16))
        for i in range(sym[5]//16):
            no, val, sz, info, other, sx = struct.unpack_from("<IIIBBH", data, i*16)
            if no == 0: continue
            e = sdata.index(b"\0", no); name = sdata[no:e].decode("latin1")
            typ = info & 0xf; bind = info >> 4
            if typ == 2 and bind in (1, 2):
                print("     FUNC GLOBAL %-40s addr=0x%06x size=%d" % (name, val, sz))
