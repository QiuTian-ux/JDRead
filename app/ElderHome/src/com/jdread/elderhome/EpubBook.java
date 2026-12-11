package com.jdread.elderhome;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * P7：EPUB 门面 —— 对上层只暴露「拼合正文 + 全局字符偏移 + TxtToc.Entry 目录」。
 *
 * 这样阅读器的分页（pageStarts/repaginate）、按键、进度（BookState 的字符偏移）、目录跳转
 * 全都不用改语义 —— 与子代理 P7 调研的结论一致（见 分析-P7-EPUB参考与选型.md 第 5.2 节）。
 *
 * 内存策略：正文按章拼成一个 String，但设上限（老设备 512 MB 级，整本驻留要留余量）；
 * 超过上限就截断并置 truncated=true，由调用方提示用户。
 */
final class EpubBook {

    /** 拼合正文上限（字符数）：约 8 MB 文本，超过就截断 */
    static final int MAX_CHARS = 4000000;

    String title = "";
    String author = "";
    String text = "";
    List<TxtToc.Entry> toc = new ArrayList<TxtToc.Entry>();
    int chapters = 0;
    boolean truncated = false;

    private EpubBook() {
    }

    static boolean isEpub(String path) {
        return path != null && path.toLowerCase().endsWith(".epub");
    }

    static boolean isCbz(String path) {
        return path != null && path.toLowerCase().endsWith(".cbz");
    }

    /** 打开并解析；有侧车缓存就直接读缓存（开书从 1～2 秒降到 100ms 级） */
    static EpubBook open(String path) {
        File src = new File(path);
        long size = src.length();
        long mtime = src.lastModified();
        EpubBook cached = readCache(path, size, mtime);
        if (cached != null) {
            return cached;
        }
        EpubBook b = parse(path);
        if (b != null && b.text != null && b.text.length() > 0) {
            writeCache(path, size, mtime, b);
        }
        return b;
    }

    /** 真正解包 + 抽文本（可能耗时：解包 + 抽所有章节文本），失败返回 null */
    private static EpubBook parse(String path) {
        EpubZip zip = EpubZip.open(path);
        if (zip == null) {
            return null;
        }
        try {
            EpubBook b = new EpubBook();
            String opf = EpubPackage.containerOpf(zip);
            EpubPackage pkg = (opf == null) ? null : EpubPackage.load(zip, opf);
            if (pkg != null) {
                b.title = pkg.title;
                b.author = pkg.author;
            }
            List<String> spine = (pkg == null) ? null : pkg.spine;
            if (spine == null || spine.isEmpty()) {
                spine = fallbackSpine(zip);        // OPF 坏了：按包内 xhtml 顺序兜底
            }
            StringBuilder sb = new StringBuilder(1 << 16);
            List<Integer> starts = new ArrayList<Integer>();
            for (int i = 0; i < spine.size(); i++) {
                if (sb.length() > MAX_CHARS) {
                    b.truncated = true;
                    break;
                }
                String xhtml = zip.text(spine.get(i));
                String t = XhtmlText.toText(xhtml);
                if (t == null || t.length() == 0) {
                    continue;
                }
                // P23 关键修复：**先规范化、再记录 offset**。
                // 目录 offset 必须与正文同一个坐标系，否则目录会全体错位
                // （症状：章节名不对、跳转跳不到、正文随机段落被当标题放大→行变高→页面大片空白）。
                t = TxtText.normalizeParagraphs(t);
                starts.add(Integer.valueOf(sb.length()));
                sb.append(t).append('\n');
                b.chapters++;
            }
            b.text = sb.toString();
            b.toc = EpubToc.build(zip, pkg, b.text, starts, spine);
            if (b.title == null || b.title.length() == 0) {
                b.title = new File(path).getName();
            }
            return b;
        } catch (Throwable t) {
            return null;
        } finally {
            zip.close();
        }
    }

    // ---------------- 侧车缓存 ----------------
    // 位置：/sdcard/.gdos/cache/<路径hash>_<文件名>.txt（正文）+ .meta（元数据与目录）
    // 失效判定：原 EPUB 的 size 与 mtime 变了就重解析；缓存永远不动原书。

    private static final int CACHE_VER = 1;
    private static final String CACHE_ALGO = "epub2";   // P23：正文改为"先规范化再拼"，旧缓存 offset 已失效

    private static File cacheDir() {
        File d = new File("/sdcard/.gdos/cache");
        if (!d.exists()) {
            d.mkdirs();
        }
        return d;
    }

    private static String cacheKey(String path) {
        return Integer.toHexString(path.hashCode()) + "_" + new File(path).getName();
    }

    static File textCacheFile(String path) {
        return new File(cacheDir(), cacheKey(path) + ".txt");
    }

    private static File metaCacheFile(String path) {
        return new File(cacheDir(), cacheKey(path) + ".meta");
    }

    private static EpubBook readCache(String path, long size, long mtime) {
        try {
            File text = textCacheFile(path);
            File meta = metaCacheFile(path);
            if (!text.exists() || !meta.exists() || text.length() <= 0) {
                return null;
            }
            BufferedReader br = new BufferedReader(new InputStreamReader(
                    new FileInputStream(meta), "UTF-8"));
            String head = br.readLine();
            if (head == null || !head.startsWith("#")) {
                br.close();
                return null;
            }
            if (head.indexOf("v=" + CACHE_VER) < 0 || head.indexOf("algo=" + CACHE_ALGO) < 0
                    || head.indexOf("size=" + size) < 0 || head.indexOf("mtime=" + mtime) < 0) {
                br.close();
                return null;      // 原书变过或规则升级 → 缓存作废
            }
            EpubBook b = new EpubBook();
            b.title = field(head, "title=");
            b.author = field(head, "author=");
            String cnt = field(head, "chapters=");
            try {
                b.chapters = Integer.parseInt(cnt);
            } catch (Throwable t) {
                b.chapters = 0;
            }
            b.truncated = "1".equals(field(head, "trunc="));
            List<TxtToc.Entry> toc = new ArrayList<TxtToc.Entry>();
            String line;
            while ((line = br.readLine()) != null) {
                if (line.length() == 0 || line.charAt(0) == '#') {
                    continue;
                }
                String[] p = line.split("\t", 3);
                if (p.length < 3) {
                    continue;
                }
                try {
                    toc.add(new TxtToc.Entry(Integer.parseInt(p[0]), Integer.parseInt(p[1]), p[2]));
                } catch (Throwable t) {
                    // 坏行跳过
                }
            }
            br.close();
            b.toc = toc;
            b.text = readText(text);
            if (b.text == null || b.text.length() == 0) {
                return null;
            }
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void writeCache(String path, long size, long mtime, EpubBook b) {
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(textCacheFile(path), false);
            fos.write(b.text.getBytes("UTF-8"));
            fos.flush();
            fos.close();
            fos = null;

            StringBuilder sb = new StringBuilder();
            sb.append("# v=").append(CACHE_VER).append(" algo=").append(CACHE_ALGO)
              .append(" size=").append(size).append(" mtime=").append(mtime)
              .append(" chapters=").append(b.chapters)
              .append(" trunc=").append(b.truncated ? "1" : "0")
              .append(" title=").append(escape(b.title))
              .append(" author=").append(escape(b.author)).append('\n');
            for (int i = 0; i < b.toc.size(); i++) {
                TxtToc.Entry e = b.toc.get(i);
                sb.append(e.level).append('\t').append(e.offset).append('\t')
                  .append(e.title.replace('\t', ' ').replace('\n', ' ')).append('\n');
            }
            sb.append("#end\n");
            fos = new FileOutputStream(metaCacheFile(path), false);
            fos.write(sb.toString().getBytes("UTF-8"));
            fos.flush();
        } catch (Throwable t) {
            // 缓存写不了不影响看书
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Throwable t) {
                    // ignore
                }
            }
        }
    }

    private static String readText(File f) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder((int) Math.min(1 << 20, f.length() + 16));
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) {
                sb.append(buf, 0, n);
            }
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (Throwable t) {
                    // ignore
                }
            }
        }
    }

    /** 头部字段取值（title=/author= 里的换行与制表符已转义） */
    private static String field(String head, String key) {
        int i = head.indexOf(key);
        if (i < 0) {
            return "";
        }
        int start = i + key.length();
        int end = head.indexOf(' ', start);
        String v = (end < 0) ? head.substring(start) : head.substring(start, end);
        return unescape(v);
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace(" ", "\\s");
    }

    private static String unescape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\s", " ").replace("\\n", "\n").replace("\\t", "\t").replace("\\\\", "\\");
    }

    /** OPF 没有 spine（或解析失败）时的兜底：包内所有 xhtml/html，按名字排序 */
    private static List<String> fallbackSpine(EpubZip zip) {
        List<String> out = new ArrayList<String>();
        List<String> all = zip.names();
        for (int i = 0; i < all.size(); i++) {
            String n = all.get(i).toLowerCase();
            if (n.endsWith(".xhtml") || n.endsWith(".html") || n.endsWith(".htm")) {
                if (n.indexOf("nav.") >= 0 || n.indexOf("toc.") >= 0) {
                    continue;      // 目录页不是正文
                }
                out.add(all.get(i));
            }
        }
        Collections.sort(out, new Comparator<String>() {
            public int compare(String a, String b) {
                return naturalCompare(a, b);
            }
        });
        return out;
    }

    /** 自然序：chapter2 在 chapter10 前面 */
    private static int naturalCompare(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int si = i;
                int sj = j;
                while (si < a.length() && Character.isDigit(a.charAt(si))) {
                    si++;
                }
                while (sj < b.length() && Character.isDigit(b.charAt(sj))) {
                    sj++;
                }
                try {
                    int na = Integer.parseInt(a.substring(i, si));
                    int nb = Integer.parseInt(b.substring(j, sj));
                    if (na != nb) {
                        return na - nb;
                    }
                } catch (Throwable t) {
                    // 数字太长就当字符串比
                }
                i = si;
                j = sj;
                continue;
            }
            if (ca != cb) {
                return ca - cb;
            }
            i++;
            j++;
        }
        return (a.length() - i) - (b.length() - j);
    }
}
