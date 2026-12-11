package com.jdread.elderhome;

import android.graphics.Typeface;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 字体库（P12）
 *
 * 内置 4 档 + **可扩展目录**：把任何 .ttf / .otf 丢进 /sdcard/.gdos/fonts/，
 * 阅读器的「字体」那一行就会多出一档（文件名就是显示名，不带扩展名）。
 * 这样以后找到更好看的字体（苹方替代、圆体、宋体…）不用改代码，摆进去就能选。
 *
 * 注意：Android 4.4 的 FreeType 对「可变字体（variable font）」支持有限，
 * 只有默认实例能正常渲染；老设备上优先用静态 ttf。
 */
final class FontStore {

    static final String DIR = "/sdcard/.gdos/fonts";

    /** 内置 4 档的显示名（顺序与 ReaderConfig.TYPEFACE_NAMES 一致） */
    private static final String[] BUILTIN_NAMES = ReaderConfig.TYPEFACE_NAMES;
    private static final String[] BUILTIN_FILES = new String[] {
            null,                                            // 0 系统默认
            "/system/fonts/FZNewShuSong_GB18030-Z10.ttf",     // 1 方正新书宋
            "/system/fonts/DroidSerif-Regular.ttf",           // 2 衬线
            "/system/fonts/DroidSansMono.ttf"                 // 3 等宽
    };

    private static String[] names;
    private static String[] files;
    private static Typeface[] cache;

    private FontStore() {
    }

    /** 重新扫目录（往 /sdcard/.gdos/fonts/ 拷了新字体后调用） */
    static synchronized void refresh() {
        List<String> n = new ArrayList<String>();
        List<String> f = new ArrayList<String>();
        for (int i = 0; i < BUILTIN_NAMES.length; i++) {
            n.add(BUILTIN_NAMES[i]);
            f.add(BUILTIN_FILES[i]);
        }
        File dir = new File(DIR);
        File[] list = dir.isDirectory() ? dir.listFiles() : null;
        if (list != null) {
            Arrays.sort(list);
            for (int i = 0; i < list.length; i++) {
                File file = list[i];
                String lower = file.getName().toLowerCase();
                if (!file.isFile() || !(lower.endsWith(".ttf") || lower.endsWith(".otf") || lower.endsWith(".ttc"))) {
                    continue;
                }
                n.add(file.getName().replaceAll("\\.[Tt][Tt][FfCc]$|\\.otf$|\\.OTF$", ""));
                f.add(file.getAbsolutePath());
            }
        }
        names = n.toArray(new String[n.size()]);
        files = f.toArray(new String[f.size()]);
        cache = new Typeface[files.length];
    }

    static synchronized String[] names() {
        if (names == null) {
            refresh();
        }
        return names;
    }

    static synchronized int count() {
        return names().length;
    }

    static synchronized String name(int i) {
        String[] a = names();
        return a[Math.max(0, Math.min(a.length - 1, i))];
    }

    /** 取字体；加载失败（文件丢了/格式不支持）就退回系统默认，绝不崩 */
    static synchronized Typeface typeface(int i) {
        if (files == null) {
            refresh();
        }
        int idx = Math.max(0, Math.min(files.length - 1, i));
        if (cache[idx] != null) {
            return cache[idx];
        }
        Typeface tf = Typeface.DEFAULT;
        String path = files[idx];
        if (path != null) {
            long t0 = android.os.SystemClock.uptimeMillis();
            try {
                tf = Typeface.createFromFile(new File(path));
            } catch (Throwable t) {
                tf = Typeface.DEFAULT;      // 字体坏了也不能让阅读器打不开
            }
            long dt = android.os.SystemClock.uptimeMillis() - t0;
            android.util.Log.d("DSHCRASH", "字体加载 " + path + " 用时 " + dt + "ms（主线程="
                    + (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) + "）");
        }
        cache[idx] = tf;
        return tf;
    }

    /** 目录里有没有这个字体文件（给"字体下载/摆放"提示用） */
    static synchronized boolean has(String fileName) {
        String[] f = files != null ? files : new String[0];
        for (int i = 0; i < f.length; i++) {
            if (f[i] != null && f[i].endsWith("/" + fileName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * P85c：后台预热字体与常用字形。
     *
     * 为什么：进书第一页的 draw 冷启动要 ~1050ms（字体文件首次加载 + FreeType 字形首建都
     * 发生在 UI 线程的 onDraw 里），用户感知就是"按了确定等一秒"。App 启动时在后台把字体
     * 加载掉、再用同尺寸画一遍常用字，把这两块成本挪到"用户还没按确定"的空档里。
     * Skia 的字体/字形缓存按 typeface+size 复用，后台焐热后前台直接受益。
     */
    static void warmAsync(final int idx, final float textSize) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    long t0 = android.os.SystemClock.uptimeMillis();
                    Typeface tf = typeface(idx);          // 字体文件加载（原本卡在首次 onDraw）
                    android.graphics.Paint p = new android.graphics.Paint();
                    p.setTypeface(tf);
                    p.setTextSize(textSize);
                    p.setAntiAlias(true);
                    // 高频常用汉字 ×2 遍：覆盖字形首建 + 常用字重光栅化
                    String warm = "的一是了我不人在他有这上们来到时大地为子中你说生国年着就那和要她出也得"
                            + "里后自以会家可下而过天去能对小多然于心学么之都好看起发当没成只如事把还用第"
                            + "的一是了我不人在他有这上们来到时大地为子中你说生国年着就那和要她出也得";
                    android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                            320, 120, android.graphics.Bitmap.Config.RGB_565);
                    android.graphics.Canvas c = new android.graphics.Canvas(bmp);
                    c.drawColor(android.graphics.Color.WHITE);
                    c.drawText(warm, 0, warm.length(), 8, 60, p);
                    bmp.recycle();
                    android.util.Log.d("DSHCRASH", "字体预热完成 idx=" + idx
                            + " 总耗时 " + (android.os.SystemClock.uptimeMillis() - t0) + "ms（后台线程）");
                } catch (Throwable t) {
                    android.util.Log.d("DSHCRASH", "字体预热失败（不影响使用）: " + t);
                }
            }
        }, "font-warm").start();
    }
}
