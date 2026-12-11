package com.jdread.elderhome;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * P7：EPUB 目录（EPUB3 的 nav.xhtml / EPUB2 的 toc.ncx / 正文标题兜底）。
 *
 * 产出与 TXT 完全同构的 {@link TxtToc.Entry}（层级 + 全局字符偏移 + 标题），
 * 所以阅读器的目录页、跳转、章首另起一页这些逻辑一行都不用改。
 *
 * href 里的 #片段 目前只定位到「该章首」（精确定位到章内锚点留到 P8）。
 */
final class EpubToc {

    private EpubToc() {
    }

    static List<TxtToc.Entry> build(EpubZip zip, EpubPackage pkg, String text,
                                    List<Integer> chapterStarts, List<String> spine) {
        List<TxtToc.Entry> out = new ArrayList<TxtToc.Entry>();
        if (pkg != null && pkg.navHref != null) {
            out = parseNav(zip.text(pkg.navHref), pkg, chapterStarts, spine);
        }
        if (out.size() < 2 && pkg != null && pkg.ncxHref != null) {
            out = parseNcx(zip.text(pkg.ncxHref), pkg, chapterStarts, spine);
        }
        if (out.size() < 2) {
            // 没有可用目录：用正文标题兜底（与 TXT 同一套正则与护栏）
            out = TxtToc.scan(text);
        }
        return out;
    }

    // ---------------- EPUB3 nav.xhtml ----------------

    private static List<TxtToc.Entry> parseNav(String html, EpubPackage pkg,
                                               List<Integer> starts, List<String> spine) {
        List<TxtToc.Entry> out = new ArrayList<TxtToc.Entry>();
        if (html == null || html.length() == 0) {
            return out;
        }
        try {
            Matcher m = Pattern.compile(
                    "(?is)<\\s*(/)?\\s*(ol|ul)\\b[^>]*>"
                            + "|<a\\b[^>]*href\\s*=\\s*\"([^\"]*)\"[^>]*>(.*?)</a>").matcher(html);
            int depth = 0;
            while (m.find()) {
                if (m.group(2) != null) {
                    if (m.group(1) == null) {
                        depth++;
                    } else if (depth > 0) {
                        depth--;
                    }
                    continue;
                }
                String href = m.group(3);
                String title = XhtmlText.toText(m.group(4)).replace('\n', ' ').trim();
                add(out, depth, title, href, pkg, starts, spine);
            }
        } catch (Throwable t) {
            // 坏 nav 不致命
        }
        return out;
    }

    // ---------------- EPUB2 toc.ncx ----------------

    private static List<TxtToc.Entry> parseNcx(String ncx, EpubPackage pkg,
                                               List<Integer> starts, List<String> spine) {
        List<TxtToc.Entry> out = new ArrayList<TxtToc.Entry>();
        if (ncx == null || ncx.length() == 0) {
            return out;
        }
        try {
            Matcher m = Pattern.compile(
                    "(?is)<navPoint\\b[^>]*>|</navPoint>|<text\\b[^>]*>(.*?)</text>"
                            + "|<content\\b[^>]*src\\s*=\\s*\"([^\"]*)\"[^>]*/?>").matcher(ncx);
            int depth = 0;
            String pendingTitle = null;
            while (m.find()) {
                String whole = m.group(0);
                if (whole.toLowerCase().startsWith("<navpoint")) {
                    depth++;
                } else if (whole.equalsIgnoreCase("</navPoint>")) {
                    if (depth > 0) {
                        depth--;
                    }
                } else if (m.group(1) != null) {
                    pendingTitle = XhtmlText.toText(m.group(1)).replace('\n', ' ').trim();
                } else if (m.group(2) != null) {
                    if (pendingTitle != null && pendingTitle.length() > 0) {
                        add(out, depth, pendingTitle, m.group(2), pkg, starts, spine);
                        pendingTitle = null;
                    }
                }
            }
        } catch (Throwable t) {
            // 坏 ncx 不致命
        }
        return out;
    }

    /** href → 该章在拼合正文里的起始偏移 */
    private static void add(List<TxtToc.Entry> out, int depth, String title, String href,
                            EpubPackage pkg, List<Integer> starts, List<String> spine) {
        if (title == null || title.length() == 0 || title.length() > 60 || href == null) {
            return;
        }
        String file = EpubZip.resolve(pkg == null ? "" : pkg.dir, href);
        int idx = indexOf(spine, file);
        if (idx < 0 || idx >= starts.size()) {
            return;
        }
        int offset = starts.get(idx).intValue();
        int level = depth <= 1 ? 1 : (depth == 2 ? 2 : 3);
        if (!out.isEmpty()) {
            TxtToc.Entry last = out.get(out.size() - 1);
            if (last.offset > offset) {
                return;             // 保证偏移单调
            }
            if (last.offset == offset && last.title.equals(title)) {
                return;
            }
        }
        out.add(new TxtToc.Entry(level, offset, title));
    }

    private static int indexOf(List<String> spine, String file) {
        if (spine == null || file == null) {
            return -1;
        }
        String want = EpubZip.norm(file).toLowerCase();
        for (int i = 0; i < spine.size(); i++) {
            String s = EpubZip.norm(spine.get(i)).toLowerCase();
            if (s.equals(want) || s.endsWith("/" + want) || want.endsWith("/" + s)) {
                return i;
            }
        }
        return -1;
    }
}
