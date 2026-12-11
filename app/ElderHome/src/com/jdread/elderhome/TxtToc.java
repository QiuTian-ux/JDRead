package com.jdread.elderhome;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * TXT 虚拟目录（阶段 1）
 *
 * · 扫描正文，按行识别「卷 / 章 / 小节」，分三级
 * · 结果缓存到**书旁同名 .toc**（例如 /sdcard/Books/小说.txt.toc），原 TXT 一字不动
 * · 缓存头行记录源文件大小与修改时间，对不上就重新解析
 *
 * 缓存格式：
 *   # src=/sdcard/Books/小说.txt size=14823 mtime=1790592000000
 *   1<TAB>0<TAB>第一卷 风起
 *   2<TAB>842<TAB>第一章 少年
 */
final class TxtToc {

    static class Entry {
        final int level;      // 1 卷/部/篇  2 章/回/节/序章…  3 小节
        final int offset;     // 在正文中的字符下标
        final String title;

        Entry(int level, int offset, String title) {
            this.level = level;
            this.offset = offset;
            this.title = title;
        }
    }

    /** 识别规则版本：改了下面任一张表或护栏就 +1，老缓存会自动重建 */
    private static final int ALGO_VERSION = 3;
    private static final String ALGO_NAME = "linestart3";
    private static final int MAX_TITLE_LEN = 60;
    private static final int DUP_WINDOW = 1024;   // 同名同层且相邻不到这么多字符 → 判为重复标题
    private static final String CN_NUM = "0-9０-９一二三四五六七八九十百千万两零〇壹贰叁肆伍陆柒捌玖拾廿卅";

    /** 英文章节：Chapter 12 / PART 3 / Section 5 */
    private static final Pattern EN_CHAPTER = Pattern.compile(
            "^(?i)(chapter|part|section|episode|prologue|epilogue)\\s*[0-9ivxlc]{0,6}([\\s:：.．\\-—].*)?$");
    /** 其他中文分卷单位：册/集/辑/折 */
    private static final Pattern CN_OTHER = Pattern.compile(
            "^(第\\s*[" + CN_NUM + "]{1,8}\\s*[册集辑折])([\\s:：、.．\\-—].*)?$");

    private static final Pattern L1 = Pattern.compile(
            "^(第\\s*[0-9一二三四五六七八九十百千零两]{1,8}\\s*[卷部篇]"
                    + "|卷\\s*[0-9一二三四五六七八九十百千零两]{1,8}"
                    + "|上[部篇]|中[部篇]|下[部篇]|序卷|终卷)"
                    + "([\\s:：、.．\\-—].*)?$");
    private static final Pattern L2 = Pattern.compile(
            "^(第\\s*[0-9一二三四五六七八九十百千零两]{1,8}\\s*[章回节话])([\\s:：、.．\\-—].*)?$");
    private static final Pattern SPECIAL = Pattern.compile(
            "^(序章|序言|序|楔子|引子|前言|终章|尾声|后记|附录|番外|大结局|结局)([\\s:：、.．\\-—].*)?$");
    private static final Pattern L3 = Pattern.compile(
            "^([0-9]{1,4}\\s*[.、．]|（[0-9一二三四五六七八九十]{1,4}）|\\([0-9]{1,4}\\)|[一二三四五六七八九十]{1,3}、)"
                    + "(\\s*\\S.{0,30})?$");

    private TxtToc() {
    }

    /** 位置 → 章节 反查（二分）：返回起始偏移不超过 offset 的最后一条 */
    static Entry entryAt(List<Entry> list, int offset) {
        if (list == null || list.isEmpty() || offset < 0) {
            return null;
        }
        int lo = 0;
        int hi = list.size() - 1;
        Entry best = null;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            Entry e = list.get(mid);
            if (e.offset <= offset) {
                best = e;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return best;
    }

    /** 取目录：优先读缓存，缓存失效或不存在则解析并写回 */
    static List<Entry> load(String bookPath) {
        File book = new File(bookPath);
        File cache = new File(bookPath + ".toc");
        long size = book.length();
        long mtime = book.lastModified();
        List<Entry> cached = readCache(cache, size, mtime);
        if (cached != null) {
            return cached;
        }
        List<Entry> parsed = parse(bookPath);
        writeCache(cache, bookPath, size, mtime, parsed);
        return parsed;
    }

    /** 只看缓存，不解析（给睡眠屏这类不该阻塞的界面用）；缓存不存在或过期返回 null */
    static List<Entry> peekCache(String bookPath) {
        try {
            File book = new File(bookPath);
            return readCache(new File(bookPath + ".toc"), book.length(), book.lastModified());
        } catch (Throwable t) {
            return null;
        }
    }

    private static List<Entry> readCache(File cache, long size, long mtime) {
        if (!cache.exists()) {
            return null;
        }
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(cache));
            String head = br.readLine();
            if (head == null || !head.startsWith("#")) {
                return null;
            }
            if (head.indexOf("size=" + size) < 0 || head.indexOf("mtime=" + mtime) < 0) {
                return null;   // 源文件变过，缓存作废
            }
            if (head.indexOf("v=" + ALGO_VERSION) < 0 || head.indexOf("algo=" + ALGO_NAME) < 0) {
                return null;   // 识别规则升级过 → 旧缓存作废（抄京东阅读：缓存要带版本 + 规则指纹）
            }
            List<Entry> out = new ArrayList<Entry>();
            String line;
            while ((line = br.readLine()) != null) {
                String[] p = line.split("\t", 3);
                if (p.length < 3) {
                    continue;
                }
                try {
                    out.add(new Entry(Integer.parseInt(p[0]), Integer.parseInt(p[1]), p[2]));
                } catch (Throwable t) {
                    // 坏行跳过
                }
            }
            return out.isEmpty() ? null : out;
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

    private static void writeCache(File cache, String src, long size, long mtime, List<Entry> entries) {
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(cache, false);
            StringBuilder sb = new StringBuilder();
            sb.append("# v=").append(ALGO_VERSION).append(" algo=").append(ALGO_NAME)
              .append(" src=").append(src).append(" size=").append(size)
              .append(" mtime=").append(mtime).append(" count=").append(entries.size()).append('\n');
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                sb.append(e.level).append('\t').append(e.offset).append('\t').append(e.title).append('\n');
            }
            fos.write(sb.toString().getBytes("UTF-8"));
            fos.write("#end\n".getBytes("UTF-8"));
        } catch (Throwable t) {
            // 写不了缓存不影响阅读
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

    /** 解析正文（与阅读器同样的编码规则：UTF-8 优先，失败退 GBK） */
    private static List<Entry> parse(String bookPath) {
        // P23：必须用**规范化后**的正文扫目录 —— 阅读器显示时也做了同样的规范化，
        // 否则 offset 会与正文错位（正文里随机段落被当标题放大 → 行变高 → 分页提前断页 → 大片空白）
        return scan(TxtText.normalizeParagraphs(TxtText.read(bookPath)));
    }

    /** 扫一段文本建目录：TXT 与 EPUB（没有 nav/ncx 时）共用同一套规则 */
    static List<Entry> scan(String text) {
        List<Entry> out = new ArrayList<Entry>();
        if (text == null || text.length() == 0) {
            return out;
        }
        int i = 0;
        while (i < text.length()) {
            int eol = text.indexOf('\n', i);
            if (eol < 0) {
                eol = text.length();
            }
            String line = text.substring(i, eol).trim();
            int level = levelOf(line);
            if (level > 0) {
                addEntry(out, level, i, line);
            }
            i = eol + 1;
        }
        return out;
    }

    /** 落目录：同名同层且挨得近的重复标题丢弃，并保证偏移单调（抄京东阅读 AlFormat 的去重） */
    private static void addEntry(List<Entry> out, int level, int offset, String title) {
        if (!out.isEmpty()) {
            Entry last = out.get(out.size() - 1);
            if (last.offset > offset) {
                return;
            }
            if (last.level == level && last.title.equals(title) && offset - last.offset < DUP_WINDOW) {
                return;
            }
        }
        out.add(new Entry(level, offset, title));
    }

    /**
     * 这一行像不像标题（= levelOf(line) > 0）。
     * P6：阅读器里的标题高亮、章首另起一页判定都调这里，别再各写一份字符比较版本。
     */
    static boolean isHeadingLine(String line) {
        return levelOf(line) > 0;
    }

    static int levelOf(String line) {
        if (line.length() == 0 || line.length() > MAX_TITLE_LEN) {
            return 0;
        }
        // 护栏：「第」前面最多两个杂字符，否则多半是正文里提到的章节名（京东阅读同款思路）
        int di = line.indexOf(0x7B2C);
        if (di > 0) {
            int noise = 0;
            for (int k = 0; k < di; k++) {
                char ch = line.charAt(k);
                if (ch == 0x20 || ch == 0x3000) {
                    continue;
                }
                if ((ch >= 0x0030 && ch <= 0x0039) || CN_NUM.indexOf(ch) >= 0) {
                    continue;
                }
                noise++;
            }
            if (noise > 2) {
                return 0;
            }
        }
        char last = line.charAt(line.length() - 1);
        if (last == '。' || last == '！' || last == '？' || last == '，' || last == '；') {
            return 0;  // 像正文句子，不是标题
        }
        if (L1.matcher(line).matches()) {
            return 1;
        }
        if (SPECIAL.matcher(line).matches()) {
            return 2;
        }
        if (L2.matcher(line).matches()) {
            return 2;
        }
        if (EN_CHAPTER.matcher(line).matches()) {
            return 2;
        }
        if (CN_OTHER.matcher(line).matches()) {
            return 1;
        }
        if (L3.matcher(line).matches()) {
            return 3;
        }
        return 0;
    }
}
