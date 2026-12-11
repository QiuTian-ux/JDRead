package com.jdread.elderhome;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * P7：XHTML → 纯文本（事件式容错，绝不对脏书抛异常）。
 *
 * 为什么不用 DOM/严格 XML 解析：EPUB 里的正文经常不是良构 XML（标签不闭合、命名空间乱、
 * 内联 SVG/奇怪的实体），用解析器很容易整章失败。这里走"标签级正则 + 自建实体表"的土办法，
 * 只求把文字按块级结构抠出来，版式（CSS/字体/图片）本阶段不还原（P7 的设计取舍）。
 */
final class XhtmlText {

    /** 遇到就把它们当换行的块级标签 */
    private static final Pattern BLOCK = Pattern.compile(
            "(?i)<\\s*/?\\s*(p|div|br|h[1-6]|li|tr|td|th|section|article|blockquote|pre|hr"
                    + "|table|thead|tbody|ul|ol|dl|dt|dd|figure|figcaption|nav|header|footer|aside)"
                    + "\\b[^>]*>");
    /** 整个丢掉（连内容）的标签 */
    private static final Pattern DROP_BLOCK = Pattern.compile(
            "(?is)<\\s*(script|style|head|svg|title)\\b[^>]*>.*?<\\s*/\\s*\\1\\s*>");
    /** 剩下的所有标签 */
    private static final Pattern ANY_TAG = Pattern.compile("<[^>]*>");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern NUM_ENTITY = Pattern.compile("&#(x?)([0-9a-fA-F]{1,6});");

    private XhtmlText() {
    }

    static String toText(String xhtml) {
        if (xhtml == null || xhtml.length() == 0) {
            return "";
        }
        try {
            String s = xhtml;
            s = COMMENT.matcher(s).replaceAll("");
            s = DROP_BLOCK.matcher(s).replaceAll("\n");
            s = BLOCK.matcher(s).replaceAll("\n");
            s = ANY_TAG.matcher(s).replaceAll("");
            s = decodeEntities(s);
            s = s.replace('\u00A0', ' ');
            s = s.replace("\r\n", "\n").replace('\r', '\n');
            return tidy(s);
        } catch (Throwable t) {
            return "";
        }
    }

    /** 从 XHTML 里取 <h1..h3> 的标题（目录兜底用） */
    static List<String> headings(String xhtml) {
        List<String> out = new ArrayList<String>();
        if (xhtml == null) {
            return out;
        }
        try {
            Matcher m = Pattern.compile("(?is)<h[1-3]\\b[^>]*>(.*?)</h[1-3]>").matcher(xhtml);
            while (m.find()) {
                String t = toText(m.group(1)).replace('\n', ' ').trim();
                if (t.length() > 0 && t.length() <= 60) {
                    out.add(t);
                }
            }
        } catch (Throwable t) {
            // ignore
        }
        return out;
    }

    /** 常见命名实体 + 数字实体（EPUB 不依赖外部 DTD，必须自建表） */
    static String decodeEntities(String s) {
        if (s == null || s.indexOf('&') < 0) {
            return s;
        }
        String r = s;
        r = r.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
             .replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
             .replace("&mdash;", "—").replace("&ndash;", "–").replace("&hellip;", "…")
             .replace("&ldquo;", "\u201C").replace("&rdquo;", "\u201D")
             .replace("&lsquo;", "\u2018").replace("&rsquo;", "\u2019")
             .replace("&middot;", "·").replace("&bull;", "•").replace("&times;", "×")
             .replace("&laquo;", "«").replace("&raquo;", "»").replace("&deg;", "°")
             .replace("&copy;", "©").replace("&reg;", "®").replace("&trade;", "™")
             .replace("&ensp;", " ").replace("&emsp;", " ").replace("&thinsp;", " ")
             .replace("&shy;", "").replace("&iexcl;", "¡").replace("&iquest;", "¿");
        try {
            Matcher m = NUM_ENTITY.matcher(r);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                int cp;
                if ("x".equals(m.group(1)) || "X".equals(m.group(1))) {
                    cp = Integer.parseInt(m.group(2), 16);
                } else {
                    cp = Integer.parseInt(m.group(2), 10);
                }
                String rep = (cp > 0 && cp <= 0x10FFFF) ? new String(Character.toChars(cp)) : "";
                m.appendReplacement(sb, Matcher.quoteReplacement(rep));
            }
            m.appendTail(sb);
            r = sb.toString();
        } catch (Throwable t) {
            // 数字实体坏了就算了
        }
        return r;
    }

    /** 规整空白：行内多空格并一个、连续空行并一个、行首尾去空白 */
    private static String tidy(String s) {
        try {
            String[] lines = s.split("\n", -1);
            StringBuilder sb = new StringBuilder(s.length());
            boolean lastBlank = true;
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].replace('\t', ' ');
                while (line.indexOf("  ") >= 0) {
                    line = line.replace("  ", " ");
                }
                line = line.trim();
                if (line.length() == 0) {
                    if (lastBlank) {
                        continue;
                    }
                    lastBlank = true;
                } else {
                    lastBlank = false;
                }
                sb.append(line).append('\n');
            }
            return sb.toString().trim();
        } catch (Throwable t) {
            return s.trim();
        }
    }
}
