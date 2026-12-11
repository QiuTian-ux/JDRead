package com.jdread.elderhome;

import org.xmlpull.v1.XmlPullParser;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * P7：EPUB 的 container.xml 解析 + OPF（package）解析 + 目录文件定位。
 * 三个步骤都先走 XmlPullParser，解析不动就退到标签级正则 —— 脏书不能让整本书打不开。
 */
final class EpubPackage {

    String opfPath = "";
    String dir = "";                 // OPF 所在目录（拼相对路径的基准）
    String title = "";
    String author = "";
    String language = "";
    String ncxHref;                  // EPUB2：toc.ncx
    String navHref;                  // EPUB3：nav.xhtml
    /** 正文顺序（已解析成包内绝对路径） */
    final List<String> spine = new ArrayList<String>();

    private EpubPackage() {
    }

    static EpubPackage load(EpubZip zip, String opfPath) {
        EpubPackage p = new EpubPackage();
        p.opfPath = EpubZip.norm(opfPath);
        p.dir = EpubZip.dirOf(p.opfPath);
        String xml = zip.text(opfPath);
        if (xml == null) {
            return p;
        }
        boolean ok = false;
        try {
            ok = p.parseXml(xml);
        } catch (Throwable t) {
            ok = false;
        }
        if (!ok || p.spine.isEmpty()) {
            p.parseRegex(xml);
        }
        return p;
    }

    /** META-INF/container.xml → OPF 路径；文件缺失就找包里第一个 .opf */
    static String containerOpf(EpubZip zip) {
        try {
            String xml = zip.text("META-INF/container.xml");
            if (xml != null) {
                String p = attrOfFirstTag(xml, "rootfile", "full-path");
                if (p != null && p.length() > 0) {
                    return EpubZip.norm(p);
                }
            }
        } catch (Throwable t) {
            // 继续兜底
        }
        List<String> all = zip.names();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).toLowerCase().endsWith(".opf")) {
                return all.get(i);
            }
        }
        return null;
    }

    // ---------------- XmlPullParser ----------------

    private boolean parseXml(String xml) throws Exception {
        XmlPullParser p = android.util.Xml.newPullParser();
        p.setInput(new StringReader(xml));
        boolean inMeta = false;
        boolean inSpine = false;
        String ncxId = null;
        String tag = null;                  // 正在收集文本的元数据标签
        StringBuilder buf = new StringBuilder();
        // 当前 <item> 的属性暂存
        String id = null;
        String href = null;
        String media = null;
        String props = null;
        List<String> itemrefs = new ArrayList<String>();

        int ev = p.getEventType();
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String n = p.getName();
                if (n == null) {
                    n = "";
                }
                if (equalsAny(n, "metadata")) {
                    inMeta = true;
                } else if (equalsAny(n, "meta") && inMeta) {
                    // 有些书用 <meta name="calibre:series"> 这类，不需要
                } else if (equalsAny(n, "title") || equalsAny(n, "creator")
                        || equalsAny(n, "language")) {
                    if (inMeta) {
                        tag = n;
                        buf.setLength(0);
                        if (p.isEmptyElementTag()) {
                            tag = null;
                        }
                    }
                } else if (equalsAny(n, "item")) {
                    id = p.getAttributeValue(null, "id");
                    href = p.getAttributeValue(null, "href");
                    media = p.getAttributeValue(null, "media-type");
                    props = p.getAttributeValue(null, "properties");
                    if (p.isEmptyElementTag()) {
                        rememberItem(id, href, media, props);
                        id = href = media = props = null;
                    }
                } else if (equalsAny(n, "spine")) {
                    inSpine = true;
                    ncxId = p.getAttributeValue(null, "toc");
                } else if (equalsAny(n, "itemref") && inSpine) {
                    String ref = p.getAttributeValue(null, "idref");
                    if (ref != null) {
                        itemrefs.add(ref);
                    }
                }
            } else if (ev == XmlPullParser.TEXT || ev == XmlPullParser.CDSECT
                    || ev == XmlPullParser.IGNORABLE_WHITESPACE) {
                if (tag != null) {
                    buf.append(p.getText());
                }
            } else if (ev == XmlPullParser.END_TAG) {
                String n = p.getName();
                if (n == null) {
                    n = "";
                }
                if (equalsAny(n, "metadata")) {
                    inMeta = false;
                } else if (equalsAny(n, "spine")) {
                    inSpine = false;
                } else if (equalsAny(n, "item")) {
                    rememberItem(id, href, media, props);
                    id = href = media = props = null;
                } else if (tag != null && equalsAny(n, tag)) {
                    String v = XhtmlText.decodeEntities(buf.toString()).trim();
                    if (v.length() > 0) {
                        if (equalsAny(n, "title") && title.length() == 0) {
                            title = v;
                        } else if (equalsAny(n, "creator") && author.length() == 0) {
                            author = v;
                        } else if (equalsAny(n, "language") && language.length() == 0) {
                            language = v;
                        }
                    }
                    tag = null;
                }
            }
            ev = p.next();
        }

        // manifest 里 id → href 的映射在 rememberItem 里存好，这里按 spine 顺序取
        for (int i = 0; i < itemrefs.size(); i++) {
            String h = idToHref.get(itemrefs.get(i));
            if (h != null) {
                spine.add(EpubZip.resolve(dir, h));
            }
        }
        if (ncxId != null && idToHref.get(ncxId) != null) {
            ncxHref = EpubZip.resolve(dir, idToHref.get(ncxId));
        }
        return title.length() > 0 || !spine.isEmpty();
    }

    private final java.util.Map<String, String> idToHref = new java.util.HashMap<String, String>();

    private void rememberItem(String id, String href, String media, String props) {
        if (id == null || href == null) {
            return;
        }
        idToHref.put(id, href);
        String low = href.toLowerCase();
        if ((media != null && media.toLowerCase().indexOf("dtbncx") >= 0)
                || low.endsWith(".ncx")) {
            if (ncxHref == null) {
                ncxHref = EpubZip.resolve(dir, href);
            }
        }
        if ((props != null && props.toLowerCase().indexOf("nav") >= 0)
                || low.endsWith("nav.xhtml") || low.endsWith("nav.html")) {
            if (navHref == null) {
                navHref = EpubZip.resolve(dir, href);
            }
        }
    }

    // ---------------- 正则兜底 ----------------

    private void parseRegex(String xml) {
        try {
            if (title.length() == 0) {
                title = firstTextOf(xml, "dc:title");
                if (title.length() == 0) {
                    title = firstTextOf(xml, "title");
                }
            }
            if (author.length() == 0) {
                author = firstTextOf(xml, "dc:creator");
                if (author.length() == 0) {
                    author = firstTextOf(xml, "creator");
                }
            }
            if (language.length() == 0) {
                language = firstTextOf(xml, "dc:language");
            }
            java.util.Map<String, String> byId = new java.util.HashMap<String, String>();
            Matcher m = Pattern.compile("(?is)<item\\b[^>]*>").matcher(xml);
            while (m.find()) {
                String tagText = m.group();
                String id = attr(tagText, "id");
                String href = attr(tagText, "href");
                String media = attr(tagText, "media-type");
                String props = attr(tagText, "properties");
                if (id != null && href != null) {
                    byId.put(id, href);
                }
                rememberItem(id, href, media, props);
            }
            Matcher s = Pattern.compile("(?is)<itemref\\b[^>]*>").matcher(xml);
            while (s.find()) {
                String ref = attr(s.group(), "idref");
                String h = ref == null ? null : byId.get(ref);
                if (h != null) {
                    spine.add(EpubZip.resolve(dir, h));
                }
            }
            String ncxId = attrOfFirstTag(xml, "spine", "toc");
            if (ncxId != null && byId.get(ncxId) != null) {
                ncxHref = EpubZip.resolve(dir, byId.get(ncxId));
            }
        } catch (Throwable t) {
            // 兜底也失败就只能读卷首
        }
    }

    // ---------------- 小工具 ----------------

    static String attr(String tagText, String name) {
        if (tagText == null || name == null) {
            return null;
        }
        Matcher m = Pattern.compile("(?i)\\b" + Pattern.quote(name) + "\\s*=\\s*\"([^\"]*)\"")
                .matcher(tagText);
        if (m.find()) {
            return m.group(1);
        }
        Matcher m2 = Pattern.compile("(?i)\\b" + Pattern.quote(name) + "\\s*=\\s*'([^']*)'")
                .matcher(tagText);
        return m2.find() ? m2.group(1) : null;
    }

    /** 取第一个 <tag ...> 里某个属性的值 */
    static String attrOfFirstTag(String xml, String tag, String name) {
        try {
            Matcher m = Pattern.compile("(?is)<" + Pattern.quote(tag) + "\\b[^>]*>").matcher(xml);
            if (m.find()) {
                return attr(m.group(), name);
            }
        } catch (Throwable t) {
            // ignore
        }
        return null;
    }

    private static String firstTextOf(String xml, String tag) {
        try {
            Matcher m = Pattern.compile("(?is)<" + Pattern.quote(tag) + "\\b[^>]*>(.*?)</"
                    + Pattern.quote(tag) + ">").matcher(xml);
            if (m.find()) {
                return XhtmlText.decodeEntities(m.group(1)).trim();
            }
        } catch (Throwable t) {
            // ignore
        }
        return "";
    }

    private static boolean equalsAny(String a, String b) {
        return a != null && a.equalsIgnoreCase(b);
    }

    private static boolean equalsAny(String a, String b, String c) {
        return equalsAny(a, b) || equalsAny(a, c);
    }
}
