package com.jdread.elderhome;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/** 纯文本读取（UTF-8 优先，替换字符过多时退回 GBK），阅读器与目录解析共用 */
final class TxtText {

    private static final int MAX_BYTES = 8 * 1024 * 1024;

    /**
     * P23：把"连续换行/空白"收敛成一个 '\n'（EPUB 抽文常在段落间留整行空白；TXT 也可能有）。
     *
     * ⚠️ 这个函数会**改变文本长度**，所以**必须先规范化、再算目录 offset**。
     * 历史 bug：EpubBook 先按"未规范化"的正文算好目录 offset，阅读器再对正文做规范化
     * （少掉 2651 个字符），于是目录全体错位 → 状态栏章节名不对、目录跳转跳不到、
     * 而且正文里随机段落被当成标题套上 1.35 倍放大 → 行变高 → 分页提前断页 → 页面大片空白。
     * 现在 TXT 与 EPUB 都在拼接时就规范化，offset/正文/目录三者一致。
     */
    static String normalizeParagraphs(String s) {
        if (s == null || s.indexOf("\n\n") < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\n') {
                int j = i;
                while (j < n) {
                    char d = s.charAt(j);
                    if (d != '\n' && d != ' ' && d != '\t' && d != '\u3000') {
                        break;
                    }
                    j++;
                }
                if (j > i + 1) {
                    sb.append('\n');
                    i = j;
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /** 上次读取是否被截断（文件超过上限）——阅读器据此给出显式提示，避免"悄悄只读一半" */
    private static volatile boolean truncated = false;

    static boolean wasTruncated() {
        return truncated;
    }

    private TxtText() {
    }

    static String read(String path) {
        FileInputStream in = null;
        try {
            File f = new File(path);
            if (!f.exists()) {
                return null;
            }
            int len = (int) Math.min(f.length(), MAX_BYTES);
            truncated = f.length() > MAX_BYTES;
            byte[] buf = new byte[len];
            in = new FileInputStream(f);
            int read = 0;
            while (read < len) {
                int n = in.read(buf, read, len - read);
                if (n < 0) {
                    break;
                }
                read += n;
            }
            String utf8 = new String(buf, 0, read, "UTF-8");
            int bad = 0;
            for (int i = 0; i < utf8.length(); i++) {
                if (utf8.charAt(i) == '\uFFFD') {
                    bad++;
                }
            }
            if (bad > 2) {
                return stripBom(new String(buf, 0, read, "GBK"));
            }
            return stripBom(utf8);
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException e) {
                    // ignore
                }
            }
        }
    }

    private static String stripBom(String s) {
        if (s != null && s.length() > 0 && s.charAt(0) == '\uFEFF') {
            return s.substring(1);
        }
        return s;
    }
}
