package com.jdread.elderhome;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.Closeable;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * P7：CBZ（图片漫画）内核 —— 与 EPUB 共用 {@link EpubZip}，只多一个"列图片 + 按需解码"。
 *
 * 内存纪律（老设备 512MB 级，实测过）：
 *   · 一次只留一页位图，翻页时先回收上一页；
 *   · 解码前先 inJustDecodeBounds 读尺寸，再按屏幕长边算 inSampleSize（2 的幂），
 *     绝不让 2400×3200 这种整页扫描图以原尺寸进内存；
 *   · 用 RGB_565 省一半内存（墨水屏本来就是灰阶）。
 */
final class CbzBook {

    final List<String> pages = new ArrayList<String>();     // 包内条目名（自然序）
    String title = "";

    private EpubZip zip;
    private Bitmap loaded;
    private int loadedIndex = -1;
    private int loadedMaxW;
    private int loadedMaxH;

    private CbzBook() {
    }

    static boolean isCbz(String path) {
        return path != null && path.toLowerCase().endsWith(".cbz");
    }

    static CbzBook open(String path) {
        EpubZip zip = EpubZip.open(path);
        if (zip == null) {
            return null;
        }
        try {
            CbzBook b = new CbzBook();
            b.zip = zip;                       // 保持打开：按需解码要用它
            b.title = new File(path).getName();
            List<String> all = zip.names();
            for (int i = 0; i < all.size(); i++) {
                if (isImage(all.get(i))) {
                    b.pages.add(all.get(i));
                }
            }
            Collections.sort(b.pages, new Comparator<String>() {
                public int compare(String a, String b) {
                    return naturalCompare(a, b);
                }
            });
            return b;
        } catch (Throwable t) {
            zip.close();
            return null;
        }
    }

    int count() {
        return pages.size();
    }

    String pageName(int index) {
        if (index < 0 || index >= pages.size()) {
            return "";
        }
        String n = pages.get(index);
        int i = n.lastIndexOf('/');
        return i < 0 ? n : n.substring(i + 1);
    }

    /** 解码第 index 页（按 maxW/maxH 降采样）；同一页重复调用走缓存 */
    Bitmap page(int index, int maxW, int maxH) {
        if (zip == null || index < 0 || index >= pages.size()) {
            return null;
        }
        if (loaded != null && loadedIndex == index && loadedMaxW == maxW && loadedMaxH == maxH) {
            return loaded;
        }
        release();
        InputStream in = null;
        InputStream in2 = null;
        try {
            String name = pages.get(index);
            // ① 只读尺寸
            in = zip.stream(name);
            if (in == null) {
                return null;
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(in, null, bounds);
            close(in);
            in = null;
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            // ② 算降采样（2 的幂），保证长边不超过屏幕长边
            int sample = 1;
            int w = bounds.outWidth;
            int h = bounds.outHeight;
            while (maxW > 0 && maxH > 0
                    && (w / (sample * 2) >= maxW || h / (sample * 2) >= maxH)) {
                sample *= 2;
                if (sample >= 16) {
                    break;      // 再大就过采样了，留点余量
                }
            }
            // ③ 真解
            in2 = zip.stream(name);
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inSampleSize = sample;
            opt.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap bmp = BitmapFactory.decodeStream(in2, null, opt);
            loaded = bmp;
            loadedIndex = index;
            loadedMaxW = maxW;
            loadedMaxH = maxH;
            return bmp;
        } catch (Throwable t) {
            return null;
        } finally {
            close(in);
            close(in2);
        }
    }

    /** 翻页前把上一页位图释放掉（老设备不释放就会 OOM） */
    void release() {
        try {
            if (loaded != null && !loaded.isRecycled()) {
                loaded.recycle();
            }
        } catch (Throwable t) {
            // ignore
        }
        loaded = null;
        loadedIndex = -1;
    }

    void close() {
        release();
        try {
            if (zip != null) {
                zip.close();
            }
        } catch (Throwable t) {
            // ignore
        }
        zip = null;
    }

    private static boolean isImage(String name) {
        String n = name.toLowerCase();
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                || n.endsWith(".webp") || n.endsWith(".bmp");
    }

    /** 自然序：page2 排在 page10 前面 */
    static int naturalCompare(String a, String b) {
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
                    // 数字太长当字符串比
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

    private static void close(Closeable c) {
        try {
            if (c != null) {
                c.close();
            }
        } catch (Throwable t) {
            // ignore
        }
    }
}
