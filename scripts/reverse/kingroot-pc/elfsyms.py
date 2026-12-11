# -*- coding: utf-8 -*-
import struct, sys
sys.stdout.reconfigure(encoding="utf-8", errors="replace")
p = r"D:\jdread\reverse\kingroot-pc\entries\assets_libtosprotection.armeabi-v7a.so"
d = open(p, "rb").read()
assert d[:4] == b"\x7fELF"
e_shoff = struct.unpack_from("<I", d, 0x20)[0]
e_shentsize = struct.unpack_from("<H", d, 0x2E)[0]
e_shnum = struct.unpack_from("<H", d, 0x30)[0]
e_shstrndx = struct.unpack_from("<H", d, 0x32)[0]
print("section headers: off=0x%x n=%d" % (e_shoff, e_shnum))

def sh(i):
    o = e_shoff + i * e_shentsize
    return struct.unpack_from("<IIIIIIIIII", d, o)  # name,type,flags,addr,off,size,link,info,align,entsize

shstr = sh(e_shstrndx)
shstr_data = d[shstr[4]:shstr[4]+shstr[5]]
def nm(off):
    e = shstr_data.index(b"\0", off)
    return shstr_data[off:e].decode()

secs = {}
for i in range(e_shnum):
    s = sh(i)
    secs[nm(s[0])] = s
print("关键节:", [k for k in secs if k in (".dynsym", ".dynstr", ".init_array", ".text", ".rodata")])

symtab = secs.get(".dynsym"); strtab = secs.get(".dynstr")
if symtab and strtab:
    data = d[symtab[4]:symtab[4]+symtab[5]]
    sdata = d[strtab[4]:strtab[4]+strtab[5]]
    n = symtab[5] // 16
    print("\n.dynsym 符号数: %d" % n)
    out = []
    for i in range(n):
        nameoff, value, size, info, other, shndx = struct.unpack_from("<IIIBBH", data, i*16)
        if nameoff == 0:
            continue
        e = sdata.index(b"\0", nameoff)
        name = sdata[nameoff:e].decode("latin1")
        typ = info & 0xf
        bind = info >> 4
        if typ in (1, 2, 10) or bind == 1:   # OBJECT/FUNC/GNU_IFUNC or GLOBAL
            out.append((bind, typ, name, value, size, shndx))
    print("导出/全局符号（bind,type,name,addr,size,shndx）:")
    for b, t, name, v, sz, sx in out:
        print("  bind=%d type=%d %-42s addr=0x%06x size=%-6d shndx=%d" % (b, t, name, v, sz, sx))
