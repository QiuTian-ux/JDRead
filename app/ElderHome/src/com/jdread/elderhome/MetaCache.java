package com.jdread.elderhome;

/**
 * 书名/作者缓存：数据库里 title 常为 NULL，就从 EPUB 里读一次并缓存起来，避免每次都解压书。
 *
 * P4：缓存已并入 /sdcard/.gdos/library.json 的 books[路径].title/author（见 Library），
 * 老文件 /sdcard/.gdos/meta.tsv 只在首次迁移时读一次，之后不再写。
 */
final class MetaCache {

    static final String FILE = Library.FILE;
    static final String LEGACY_FILE = "/sdcard/.gdos/meta.tsv";

    private MetaCache() {
    }

    static String[] get(String path) {
        String[] v = Library.meta(path);
        if (v != null) {
            return v;
        }
        String[] r = EbookMeta.read(path);
        if (r != null) {
            Library.putMeta(path, r[0], r[1]);
        }
        return r;
    }
}
