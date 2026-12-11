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
 * P7：自建书架 —— 不再依赖京东读书的数据库快照 /sdcard/.gdos/books.db。
 *
 * 书从两个地方来：
 *   ① 收件箱 /sdcard/Books（传书进来的、用户自己拷的）
 *   ② 预置书 /system/media/prebooks（出厂自带的那几本）
 * 排序：先按「最近在读」（library.json 的 lastTs 倒序），再按名字。
 * 书名/作者：library.json 里有的直接用；没有就用 EbookMeta 轻量读一次 OPF（EPUB）并写回缓存，最后退成文件名。
 */
final class Shelf {

    static final String INBOX = "/sdcard/Books";
    static final String PREBOOKS = "/system/media/prebooks";
    private static final String[] EXTS = new String[] { ".txt", ".epub", ".cbz" };

    private Shelf() {
    }

    static boolean isBookFile(String name) {
        if (name == null) {
            return false;
        }
        String n = name.toLowerCase();
        for (int i = 0; i < EXTS.length; i++) {
            if (n.endsWith(EXTS[i])) {
                return true;
            }
        }
        return false;
    }

    /** 书单（最多 limit 本） */
    static List<Book> load(int limit) {
        List<Book> out = new ArrayList<Book>();
        List<String> seen = new ArrayList<String>();

        // ① 有阅读记录的书优先，按最近读排序
        List<BookState> states = BookState.all();
        for (int i = 0; i < states.size() && out.size() < limit; i++) {
            String path = states.get(i).path;
            if (path == null || path.length() == 0 || !isBookFile(path) || seen.contains(path)) {
                continue;
            }
            if (!new File(path).exists()) {
                continue;                 // 文件删了就不列
            }
            seen.add(path);
            out.add(make(path));
        }

        // ② 收件箱 + 预置书目录（没读过的按名字排）
        addDir(out, seen, new File(INBOX), limit);
        addDir(out, seen, new File(PREBOOKS), limit);
        return out;
    }

    private static void addDir(List<Book> out, List<String> seen, File dir, int limit) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        List<File> sorted = new ArrayList<File>();
        for (int i = 0; i < files.length; i++) {
            if (files[i].isFile() && isBookFile(files[i].getName())) {
                sorted.add(files[i]);
            }
        }
        Collections.sort(sorted, new Comparator<File>() {
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (int i = 0; i < sorted.size() && out.size() < limit; i++) {
            String path = sorted.get(i).getAbsolutePath();
            if (seen.contains(path)) {
                continue;
            }
            seen.add(path);
            out.add(make(path));
        }
    }

    /** 组装一本书：书名/作者优先取缓存（library.json → 轻量 OPF），最后退成文件名 */
    private static Book make(String path) {
        String title = null;
        String author = null;
        String[] meta = Library.meta(path);
        if (meta != null) {
            title = meta[0];
            author = meta[1];
        }
        if ((title == null || title.length() == 0) && path.toLowerCase().endsWith(".epub")) {
            String[] m = MetaCache.get(path);      // 内部会用 EbookMeta 读 OPF 并写回 library.json
            if (m != null) {
                title = m[0];
                author = m[1];
            }
        }
        if (title == null || title.length() == 0) {
            title = stripExt(new File(path).getName());
        }
        BookState s = BookState.get(path);
        String progress = s.percent > 0 ? (s.percent + "%") : "";
        return new Book(title, author, path, progress);
    }

    private static String stripExt(String name) {
        int i = name.lastIndexOf('.');
        return i > 0 ? name.substring(0, i) : name;
    }

    /** 最近在读的那本（首页"继续阅读"用） */
    static Book lastRead() {
        List<Book> l = load(1);
        return l.isEmpty() ? null : l.get(0);
    }
}
