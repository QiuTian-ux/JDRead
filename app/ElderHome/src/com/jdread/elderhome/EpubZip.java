package com.jdread.elderhome;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * P7：EPUB / CBZ 共用的 ZIP 内核（只用 java.util.zip，Android 平台自带，不引任何第三方 jar）。
 *
 * 设计要点（来自 P7 调研）：
 *   · 用 ZipFile + getEntry() 随机访问（ZipInputStream 只能顺序读，读目录/OPF 会很别扭）；
 *   · ZipFile 需要真实文件路径（/sdcard/...），不能是 content:// 流；
 *   · 条目名大小写不统一 → 查找时先精确匹配，再退化成忽略大小写的后缀匹配；
 *   · 读文本时按 charset 解码，失败退 GB18030（与 TxtText 的判定口径一致）。
 */
final class EpubZip {

    private ZipFile zip;
    private final String path;

    private EpubZip(ZipFile z, String p) {
        zip = z;
        path = p;
    }

    static boolean isZip(String path) {
        return path != null && path.toLowerCase().endsWith(".epub")
                || (path != null && path.toLowerCase().endsWith(".cbz"));
    }

    static EpubZip open(String path) {
        try {
            File f = new File(path);
            if (!f.exists() || f.length() <= 0) {
                return null;
            }
            EpubZip e = new EpubZip(new ZipFile(f), path);
            return e;
        } catch (Throwable t) {
            return null;
        }
    }

    String path() {
        return path;
    }

    /** 全部条目名（目录项跳过） */
    List<String> names() {
        List<String> out = new ArrayList<String>();
        try {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en != null && en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e != null && !e.isDirectory()) {
                    out.add(e.getName());
                }
            }
        } catch (Throwable t) {
            // 坏包就当空
        }
        return out;
    }

    /** 找条目的真实名字（忽略大小写、忽略开头的 ./ 与 /） */
    String find(String name) {
        if (name == null || name.length() == 0) {
            return null;
        }
        String want = norm(name);
        try {
            if (zip.getEntry(name) != null) {
                return name;
            }
        } catch (Throwable t) {
            // ignore
        }
        List<String> all = names();
        for (int i = 0; i < all.size(); i++) {
            if (norm(all.get(i)).equals(want)) {
                return all.get(i);
            }
        }
        for (int i = 0; i < all.size(); i++) {
            if (norm(all.get(i)).endsWith("/" + want)) {
                return all.get(i);
            }
        }
        return null;
    }

    /** 取条目字节；不存在返回 null */
    byte[] bytes(String name) {
        InputStream in = null;
        ByteArrayOutputStream bos = null;
        try {
            String real = find(name);
            if (real == null) {
                return null;
            }
            ZipEntry e = zip.getEntry(real);
            if (e == null) {
                return null;
            }
            in = zip.getInputStream(e);
            bos = new ByteArrayOutputStream(Math.max(1024, (int) Math.min(1 << 20, e.getSize())));
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            close(in);
            close(bos);
        }
    }

    /** 取条目流（CBZ 解码图片用：不把整个压缩数据读进内存）；不存在返回 null */
    InputStream stream(String name) {
        try {
            String real = find(name);
            if (real == null) {
                return null;
            }
            ZipEntry e = zip.getEntry(real);
            return e == null ? null : zip.getInputStream(e);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 取文本；先按 UTF-8 解，出现替换字符再退 GB18030 */
    String text(String name) {
        byte[] b = bytes(name);
        if (b == null) {
            return null;
        }
        try {
            String s = new String(b, "UTF-8");
            if (s.indexOf('\uFFFD') >= 0) {
                String g = new String(b, "GB18030");
                if (g.indexOf('\uFFFD') < 0) {
                    return g;
                }
            }
            return s;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 条目在包内的目录（用于拼相对路径），没有目录返回 "" */
    static String dirOf(String entryName) {
        if (entryName == null) {
            return "";
        }
        int i = entryName.lastIndexOf('/');
        return i <= 0 ? "" : entryName.substring(0, i + 1);
    }

    /** 以 base 目录为基准解析相对路径（处理 ../ 与 ./） */
    static String resolve(String baseDir, String href) {
        if (href == null) {
            return null;
        }
        String h = href.trim();
        int hash = h.indexOf('#');
        if (hash >= 0) {
            h = h.substring(0, hash);       // 片段先丢掉（精确定位留给目录跳转）
        }
        try {
            h = java.net.URLDecoder.decode(h, "UTF-8");
        } catch (Throwable t) {
            // 非编码名直接用
        }
        if (h.startsWith("/")) {
            return norm(h);
        }
        String full = (baseDir == null ? "" : baseDir) + h;
        String[] parts = norm(full).split("/");
        List<String> stack = new ArrayList<String>();
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            if (p.length() == 0 || ".".equals(p)) {
                continue;
            }
            if ("..".equals(p)) {
                if (stack.size() > 0) {
                    stack.remove(stack.size() - 1);
                }
                continue;
            }
            stack.add(p);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < stack.size(); i++) {
            if (i > 0) {
                sb.append('/');
            }
            sb.append(stack.get(i));
        }
        return sb.toString();
    }

    static String norm(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replace('\\', '/');
        while (t.startsWith("./")) {
            t = t.substring(2);
        }
        while (t.startsWith("/")) {
            t = t.substring(1);
        }
        return t;
    }

    void close() {
        try {
            if (zip != null) {
                zip.close();
            }
        } catch (Throwable t) {
            // ignore
        }
        zip = null;
    }

    private static void close(java.io.Closeable c) {
        try {
            if (c != null) {
                c.close();
            }
        } catch (Throwable t) {
            // ignore
        }
    }
}
