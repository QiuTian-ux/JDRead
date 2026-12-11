package com.jdread.elderhome;

import java.io.File;
import java.util.List;

/**
 * 每本书的阅读状态（书架进度、详情页、读完标记都从这里读）。
 *
 * P4：存储已并入 /sdcard/.gdos/library.json 的 books[路径]（见 Library），
 * 这个类现在只做「数据模型 + 格式化」，读写全部委托给 Library 一处。
 * 老文件 /sdcard/.gdos/bookstate.tsv 只在首次迁移时读一次，之后不再写。
 */
final class BookState {

    /** 现在的存储文件 */
    static final String FILE = Library.FILE;
    /** 老的 TSV（只读一次用于迁移） */
    static final String LEGACY_FILE = "/sdcard/.gdos/bookstate.tsv";

    String path = "";
    long firstTs = 0;
    long lastTs = 0;
    int offset = 0;
    int percent = 0;
    int chars = 0;
    boolean finished = false;

    static BookState get(String path) {
        String p = path == null ? "" : path;
        List<BookState> all = all();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).path.equals(p)) {
                return all.get(i);
            }
        }
        BookState s = new BookState();
        s.path = p;
        return s;
    }

    static List<BookState> all() {
        return Library.all();
    }

    /**
     * 阅读器/书房更新状态：只改传进来的字段，其它保留。
     * chars<=0 表示不改；ts<=0 用当前时间。
     */
    static void update(String path, long ts, int offset, int percent, int chars, boolean finished) {
        Library.update(path, ts, offset, percent, chars, finished);
    }

    /** 清空全部阅读记录（高级设置里的「清空阅读记录」） */
    static void clear() {
        Library.clear();
    }

    /** 没被阅读器打开过的书：按文件大小估算字数（中文 UTF-8 约 3 字节/字） */
    static int estimateChars(String path) {
        try {
            File f = new File(path);
            long len = f.length();
            if (len <= 0) {
                return 0;
            }
            return (int) (len / 3);
        } catch (Throwable t) {
            return 0;
        }
    }

    static String fmtTime(long ts) {
        if (ts <= 0) {
            return "—";
        }
        try {
            return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA)
                    .format(new java.util.Date(ts));
        } catch (Throwable t) {
            return "—";
        }
    }

    static String fmtChars(int chars) {
        if (chars <= 0) {
            return "未知";
        }
        if (chars >= 10000) {
            return (chars / 10000) + " 万字";
        }
        return chars + " 字";
    }
}
