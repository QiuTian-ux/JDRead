package com.jdread.elderhome;

/** 一本书的模型（来自京东读书书库快照 /sdcard/.gdos/books.db 的 Metadata 表） */
public class Book {
    public String title;
    public String author;
    public String path;
    public String progress;

    public Book(String title, String author, String path, String progress) {
        this.title = title;
        this.author = author;
        this.path = path;
        this.progress = progress;
    }

    /** 列表里显示的一行文字 */
    public String display() {
        String t = (title == null || title.length() == 0) ? fileName() : title;
        String a = (author == null || author.length() == 0) ? "" : ("  " + author);
        String p = (progress == null || progress.length() == 0) ? "" : ("   [" + progress + "]");
        return t + a + p;
    }

    public String fileName() {
        if (path == null) {
            return "(未知)";
        }
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : path;
    }
}
