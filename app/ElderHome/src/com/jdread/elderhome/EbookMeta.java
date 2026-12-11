package com.jdread.elderhome;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 轻量 EPUB 元数据读取：只读 zip 里的 META-INF/container.xml → OPF → dc:title / dc:creator。
 * 不依赖任何第三方库，Android 4.4 可用。
 */
final class EbookMeta {

    private static final Pattern ROOTFILE = Pattern.compile("full-path\\s*=\\s*\"([^\"]+)\"");

    private EbookMeta() {
    }

    /** 返回 {title, author}；读不到返回 null */
    static String[] read(String path) {
        ZipFile zf = null;
        try {
            zf = new ZipFile(path);
            String opf = findOpf(zf);
            if (opf == null) {
                return null;
            }
            ZipEntry entry = zf.getEntry(opf);
            if (entry == null) {
                return null;
            }
            String xml = readAll(zf.getInputStream(entry), 200 * 1024);
            String title = tag(xml, "title");
            String creator = tag(xml, "creator");
            if ((title == null || title.length() == 0) && (creator == null || creator.length() == 0)) {
                return null;
            }
            return new String[] { title == null ? "" : title, creator == null ? "" : creator };
        } catch (Throwable t) {
            return null;
        } finally {
            if (zf != null) {
                try {
                    zf.close();
                } catch (Throwable t) {
                    // ignore
                }
            }
        }
    }

    private static String findOpf(ZipFile zf) {
        try {
            ZipEntry c = zf.getEntry("META-INF/container.xml");
            if (c != null) {
                String xml = readAll(zf.getInputStream(c), 32 * 1024);
                Matcher m = ROOTFILE.matcher(xml);
                if (m.find()) {
                    return m.group(1);
                }
            }
        } catch (Throwable t) {
            // 继续用兜底扫描
        }
        Enumeration<? extends ZipEntry> en = zf.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (e.getName().toLowerCase().endsWith(".opf")) {
                return e.getName();
            }
        }
        return null;
    }

    private static String tag(String xml, String name) {
        try {
            Matcher m = Pattern.compile("<dc:" + name + "[^>]*>([\\s\\S]{0,300}?)</dc:" + name + ">",
                    Pattern.CASE_INSENSITIVE).matcher(xml);
            if (m.find()) {
                String v = m.group(1).trim();
                v = v.replaceAll("<[^>]+>", "");
                return unescape(v);
            }
        } catch (Throwable t) {
            // ignore
        }
        return null;
    }

    private static String unescape(String s) {
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
                .replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim();
    }

    private static String readAll(InputStream in, int max) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0 && bos.size() < max) {
            bos.write(buf, 0, n);
        }
        in.close();
        return new String(bos.toByteArray(), "UTF-8");
    }
}
