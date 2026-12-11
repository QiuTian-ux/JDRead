package com.jdread.elderhome;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * P4：每本书的唯一存储 —— /sdcard/.gdos/library.json
 *
 * 为什么收敛：以前一本书的信息散在三个文件里
 *   · /sdcard/.gdos/bookstate.tsv       路径 首读 末读 偏移 百分比 字数 读完
 *   · /sdcard/.gdos/meta.tsv            路径 书名 作者
 *   · /sdcard/.gdos/reader_config.json  books[路径] 偏移 / 读完 / 本书设置
 *   · /sdcard/.gdos/reading.txt         路径 百分比 偏移 时间（更老的一版）
 * 现在一个 library.json：books[路径] = {offset, percent, chars, finished, finishedAt,
 *   firstTs, lastTs, title, author, settings:{...}}
 *
 * 一次性迁移：library.json 不存在时把上面四个老文件合并进来（老文件一个都不删，可回退）。
 */
final class Library {

    static final String FILE = "/sdcard/.gdos/library.json";
    static final int VERSION = 2;

    private static final String LEGACY_BOOKSTATE = "/sdcard/.gdos/bookstate.tsv";
    private static final String LEGACY_META = "/sdcard/.gdos/meta.tsv";
    private static final String LEGACY_PROGRESS = "/sdcard/.gdos/reading.txt";
    private static final String LEGACY_READER = "/sdcard/.gdos/reader_config.json";

    private static JSONObject books;      // path -> JSONObject
    private static boolean migrated = false;

    private Library() {
    }

    static synchronized void ensureMigrated() {
        if (migrated) {
            return;
        }
        migrated = true;
        load();
        if (books.length() > 0) {
            return;
        }
        JSONObject merged = readLegacy();
        if (merged.length() == 0) {
            return;
        }
        books = merged;
        write();
    }

    /** 某本书的原始记录（拷贝，改它不会影响缓存；用完要 putBook 保存） */
    static synchronized JSONObject book(String path) {
        ensureMigrated();
        JSONObject o = books.optJSONObject(path);
        if (o == null) {
            return null;
        }
        try {
            return new JSONObject(o.toString());
        } catch (Throwable t) {
            return null;
        }
    }

    static synchronized void putBook(String path, JSONObject o) {
        ensureMigrated();
        if (path == null || path.length() == 0 || o == null) {
            return;
        }
        try {
            books.put(path, o);
            write();
        } catch (Throwable t) {
            // 写不进去不影响阅读
        }
    }

    /** 更新阅读状态：只改传进来的字段（offset/percent >= 0 才改，chars > 0 才改，finished 只置真） */
    static synchronized void update(String path, long ts, int offset, int percent, int chars,
                                    boolean finished) {
        ensureMigrated();
        if (path == null || path.length() == 0) {
            return;
        }
        if (ts <= 0) {
            ts = System.currentTimeMillis();
        }
        try {
            JSONObject b = books.optJSONObject(path);
            if (b == null) {
                b = new JSONObject();
                b.put("firstTs", ts);
            }
            if (offset >= 0) {
                b.put("offset", offset);
            }
            if (percent >= 0) {
                b.put("percent", percent);
            }
            if (chars > 0) {
                b.put("chars", chars);
            }
            if (finished) {
                b.put("finished", true);
            }
            b.put("lastTs", ts);
            books.put(path, b);
            write();
        } catch (Throwable t) {
            // 写不进去不影响阅读
        }
    }

    /** 本书自己的设置（仅本书模式的那一套）；没有返回 null */
    static synchronized JSONObject settings(String path) {
        JSONObject b = book(path);
        return b == null ? null : b.optJSONObject("settings");
    }

    static synchronized void putSettings(String path, JSONObject settings) {
        ensureMigrated();
        if (path == null || path.length() == 0) {
            return;
        }
        try {
            JSONObject b = books.optJSONObject(path);
            if (b == null) {
                b = new JSONObject();
            }
            if (settings == null) {
                b.remove("settings");
            } else {
                b.put("settings", settings);
            }
            books.put(path, b);
            write();
        } catch (Throwable t) {
            // ignore
        }
    }

    /** 本书的高光选区（字符级 startCharIndex/endCharIndex + 样式），没有返回空表 */
    static synchronized java.util.List<Selection> highlights(String path) {
        java.util.List<Selection> out = new java.util.ArrayList<Selection>();
        try {
            JSONObject b = book(path);
            if (b == null) {
                return out;
            }
            org.json.JSONArray a = b.optJSONArray("hl");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) {
                    // P64：highlightStyle 为持久化字段（新键）；旧数据的 "st" 键做兼容映射
                    // （旧1浅灰带/2深灰带→荧光笔；3/4/5 线型→铅笔线）
                    int hlStyle;
                    if (o.has("highlightStyle")) {
                        hlStyle = o.optInt("highlightStyle", 2);
                    } else {
                        int oldSt = o.optInt("st", 2);
                        hlStyle = (oldSt == 3 || oldSt == 4 || oldSt == 5) ? 1 : 2;
                    }
                    out.add(new Selection(o.optInt("s", 0), o.optInt("e", 0), hlStyle));
                }
            }
        } catch (Throwable t) {
            // 读不出来就当没有
        }
        return out;
    }

    /** 存高光：整表覆盖（调用方传全量列表） */
    static synchronized void putHighlights(String path, java.util.List<Selection> list) {
        try {
            JSONObject b = book(path);
            if (b == null) {
                b = new JSONObject();
            }
            org.json.JSONArray a = new org.json.JSONArray();
            for (int i = 0; list != null && i < list.size(); i++) {
                Selection sel = list.get(i);
                JSONObject o = new JSONObject();
                o.put("s", sel.startCharIndex);
                o.put("e", sel.endCharIndex);
                o.put("highlightStyle", sel.highlightStyle);   // P64：持久化样式（重开恢复）
                a.put(o);
            }
            b.put("hl", a);
            putBook(path, b);
        } catch (Throwable t) {
            // 存不了就算了，不影响阅读
        }
    }

    static synchronized String[] meta(String path) {
        ensureMigrated();
        JSONObject b = books.optJSONObject(path);
        if (b == null) {
            return null;
        }
        String title = b.optString("title", "");
        String author = b.optString("author", "");
        if (title.length() == 0 && author.length() == 0) {
            return null;
        }
        return new String[] { title, author };
    }

    static synchronized void putMeta(String path, String title, String author) {
        ensureMigrated();
        if (path == null || path.length() == 0) {
            return;
        }
        try {
            JSONObject b = books.optJSONObject(path);
            if (b == null) {
                b = new JSONObject();
            }
            b.put("title", title == null ? "" : title);
            b.put("author", author == null ? "" : author);
            books.put(path, b);
            write();
        } catch (Throwable t) {
            // ignore
        }
    }

    /** 书架用：按最后阅读时间倒序 */
    static synchronized List<BookState> all() {
        ensureMigrated();
        List<BookState> out = new ArrayList<BookState>();
        Iterator<String> it = books.keys();
        while (it.hasNext()) {
            String path = it.next();
            JSONObject b = books.optJSONObject(path);
            if (b == null) {
                continue;
            }
            BookState s = new BookState();
            s.path = path;
            s.firstTs = b.optLong("firstTs", 0);
            s.lastTs = b.optLong("lastTs", 0);
            s.offset = b.optInt("offset", 0);
            s.percent = b.optInt("percent", 0);
            s.chars = b.optInt("chars", 0);
            s.finished = b.optBoolean("finished", false);
            out.add(s);
        }
        Collections.sort(out, new Comparator<BookState>() {
            public int compare(BookState a, BookState b) {
                return b.lastTs == a.lastTs ? 0 : (b.lastTs > a.lastTs ? 1 : -1);
            }
        });
        return out;
    }

    /** 清空全部阅读记录（保留每本书的元数据与本书设置？—— 全清，和老的「清空阅读记录」一致） */
    static synchronized void clear() {
        ensureMigrated();
        books = new JSONObject();
        write();
    }

    /** 只清书名/作者缓存（老「清理元数据缓存」） */
    static synchronized void clearMeta() {
        ensureMigrated();
        Iterator<String> it = books.keys();
        List<String> paths = new ArrayList<String>();
        while (it.hasNext()) {
            paths.add(it.next());
        }
        for (int i = 0; i < paths.size(); i++) {
            JSONObject b = books.optJSONObject(paths.get(i));
            if (b != null) {
                b.remove("title");
                b.remove("author");
            }
        }
        write();
    }

    // ---------------- 内部 ----------------

    private static void load() {
        if (books != null) {
            return;
        }
        books = new JSONObject();
        JSONObject root = readJson(FILE);
        if (root == null) {
            return;
        }
        JSONObject b = root.optJSONObject("books");
        if (b != null) {
            books = b;
        }
    }

    private static boolean write() {
        try {
            JSONObject root = new JSONObject();
            root.put("version", VERSION);
            root.put("migratedAt", System.currentTimeMillis());
            JSONObject out = new JSONObject();
            Iterator<String> it = books.keys();
            while (it.hasNext()) {
                String k = it.next();
                out.put(k, books.optJSONObject(k));
            }
            root.put("books", out);
            File f = new File(FILE);
            if (f.getParentFile() != null) {
                f.getParentFile().mkdirs();
            }
            FileOutputStream fos = new FileOutputStream(f, false);
            fos.write(root.toString(1).replace("\\/", "/").getBytes("UTF-8"));
            fos.flush();
            fos.close();
            books = out;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 合并四个老文件 */
    private static JSONObject readLegacy() {
        JSONObject out = new JSONObject();
        try {
            // ① bookstate.tsv：path firstTs lastTs offset percent chars finished
            BufferedReader br = null;
            try {
                File f = new File(LEGACY_BOOKSTATE);
                if (f.exists()) {
                    br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.length() == 0 || line.charAt(0) == '#') {
                            continue;
                        }
                        String[] p = line.split("\t");
                        if (p.length < 3) {
                            continue;
                        }
                        JSONObject b = entry(out, p[0]);
                        b.put("firstTs", parseLong(p, 1));
                        b.put("lastTs", parseLong(p, 2));
                        b.put("offset", (int) parseLong(p, 3));
                        b.put("percent", (int) parseLong(p, 4));
                        b.put("chars", (int) parseLong(p, 5));
                        if (p.length > 6 && "1".equals(p[6])) {
                            b.put("finished", true);
                        }
                    }
                }
            } catch (Throwable t) {
                // 老文件坏了就当没有
            } finally {
                close(br);
            }

            // ② reader_config.json 的 books 段：位置 / 读完 / 本书设置
            JSONObject legacy = readJson(LEGACY_READER);
            if (legacy != null) {
                JSONObject lb = legacy.optJSONObject("books");
                if (lb != null) {
                    Iterator<String> it = lb.keys();
                    while (it.hasNext()) {
                        String path = it.next();
                        JSONObject src = lb.optJSONObject(path);
                        if (src == null) {
                            continue;
                        }
                        JSONObject b = entry(out, path);
                        if (src.has("offset")) {
                            b.put("offset", src.optInt("offset", 0));
                        }
                        if (src.optBoolean("finished", false)) {
                            b.put("finished", true);
                            b.put("finishedAt", src.optLong("finishedAt", 0));
                        }
                        // 本书设置（仅本书模式写过的那些键）
                        JSONObject st = new JSONObject();
                        String[] keys = new String[] { "fontSize", "lineSpacing", "letterScale",
                                "marginXPct", "marginYPct", "paraSpace", "indent", "typeface",
                                "tocLevel", "bold", "smooth", "contrast", "orientation", "refreshEvery" };
                        boolean anySetting = false;
                        for (int i = 0; i < keys.length; i++) {
                            if (src.has(keys[i])) {
                                st.put(keys[i], src.opt(keys[i]));
                                anySetting = true;
                            }
                        }
                        if (anySetting) {
                            b.put("settings", st);
                        }
                    }
                }
            }

            // ③ meta.tsv：path title author
            BufferedReader mr = null;
            try {
                File f = new File(LEGACY_META);
                if (f.exists()) {
                    mr = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                    String line;
                    while ((line = mr.readLine()) != null) {
                        String[] p = line.split("\t", -1);
                        if (p.length >= 3 && p[0].length() > 0) {
                            JSONObject b = entry(out, p[0]);
                            b.put("title", p[1]);
                            b.put("author", p[2]);
                        }
                    }
                }
            } catch (Throwable t) {
                // ignore
            } finally {
                close(mr);
            }

            // ④ reading.txt：path percent offset ts（最老的一版，只在还没有记录时补）
            BufferedReader pr = null;
            try {
                File f = new File(LEGACY_PROGRESS);
                if (f.exists()) {
                    pr = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                    String line;
                    while ((line = pr.readLine()) != null) {
                        String[] p = line.split("\t");
                        if (p.length >= 3 && p[0].length() > 0) {
                            JSONObject b = entry(out, p[0]);
                            if (!b.has("percent")) {
                                b.put("percent", (int) parseLong(p, 1));
                            }
                            if (!b.has("offset")) {
                                b.put("offset", (int) parseLong(p, 2));
                            }
                            if (p.length > 3 && !b.has("lastTs")) {
                                b.put("lastTs", parseLong(p, 3));
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                // ignore
            } finally {
                close(pr);
            }
        } catch (Throwable t) {
            // 迁移失败就当空书架，绝不影响启动
        }
        return out;
    }

    private static JSONObject entry(JSONObject out, String path) throws Exception {
        JSONObject b = out.optJSONObject(path);
        if (b == null) {
            b = new JSONObject();
            out.put(path, b);
        }
        return b;
    }

    private static long parseLong(String[] p, int idx) {
        if (idx >= p.length) {
            return 0;
        }
        try {
            return Long.parseLong(p[idx].trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    private static JSONObject readJson(String path) {
        BufferedReader br = null;
        try {
            File f = new File(path);
            if (!f.exists()) {
                return null;
            }
            br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            String s = sb.toString().trim();
            return s.length() == 0 ? null : new JSONObject(s);
        } catch (Throwable t) {
            return null;
        } finally {
            close(br);
        }
    }

    private static void close(BufferedReader br) {
        if (br != null) {
            try {
                br.close();
            } catch (Throwable t) {
                // ignore
            }
        }
    }
}
