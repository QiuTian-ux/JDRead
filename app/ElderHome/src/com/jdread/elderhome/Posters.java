package com.jdread.elderhome;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * P57：休眠海报系统 —— 把用户图片处理成墨水屏待机图并写入系统待机图目录。
 *
 * 管线：decode → 灰度 → 居中裁剪 1072×1448 → Floyd-Steinberg 抖动（16 级灰）→ PNG →
 *       su cp 到 /data/local/assets/images/standby-1..3.png。
 * M1 实验（阶段55）已验证：系统息屏时读取该目录显示（用户肉眼确认）。
 *
 * 图片来源：扫码 Web UI 上传（HttpShareServer /poster，只收 1072×1448）或 adb 放入 DIR。
 */
public final class Posters {

    public static final String DIR = "/sdcard/.gdos/posters";           // 海报图文件夹
    public static final String OUT_DIR = "/data/local/assets/images";   // 系统待机图目录
    // P60：待机图正确规格 = 1448×1072（横版）——系统待机按横屏 buffer 解释，
    // 竖版图（1072×1448）会被错切出白块（M1+方向判定图实验定案）。竖版源图自动旋转适配。
    public static final int W = 1448;
    public static final int H = 1072;
    public static final int SLOTS = 3;
    public static final int MAX_POSTERS = 8;              // 海报上限（Web UI/网格同步）                                   // standby-1..3
    private static final String[] EXTS = { ".png", ".jpg", ".jpeg", ".bmp", ".webp" };

    private Posters() {
    }

    /** 文件夹里的候选图（文件名排序） */
    public static List<String> list() {
        List<String> out = new ArrayList<String>();
        File[] fs = new File(DIR).listFiles();
        if (fs != null) {
            Arrays.sort(fs);
            for (int i = 0; i < fs.length; i++) {
                if (!fs[i].isFile()) {
                    continue;
                }
                String n = fs[i].getName().toLowerCase();
                for (int k = 0; k < EXTS.length; k++) {
                    if (n.endsWith(EXTS[k])) {
                        out.add(fs[i].getName());
                        break;
                    }
                }
            }
        }
        return out;
    }

    /** 图片尺寸是否就是屏幕尺寸（Web UI「只收尺寸对的图」的校验规则） */
    public static boolean isExactSize(String path) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        return o.outWidth == W && o.outHeight == H;
    }

    /**
     * 应用海报（P59 双模式）：random=随机取最多 3 张写 standby-1..N；fixed=写 poster_fixed 一张到 standby-1。
     * 返回给 UI 的结果说明（多行）。
     */
    public static String apply(String mode, String picked) {
        List<String> all = list();
        if (all.isEmpty()) {
            return "文件夹里还没有图片：" + DIR + "（扫码 Web UI 可上传）";
        }
        List<String> chosen = new ArrayList<String>();
        boolean fixedMode = "fixed".equals(mode) && picked != null && all.contains(picked);
        if (fixedMode) {
            chosen.add(picked);
        } else {
            Random rnd = new Random();
            ArrayList<String> pool = new ArrayList<String>(all);
            while (chosen.size() < SLOTS && !pool.isEmpty()) {
                chosen.add(pool.remove(rnd.nextInt(pool.size())));
            }
        }
        StringBuilder log = new StringBuilder();
        clearSlots(fixedMode ? 1 : chosen.size());
        int slot = 0;
        for (int i = 0; i < chosen.size() && slot < SLOTS; i++) {
            String name = chosen.get(i);
            Bitmap dith = renderForStandby(new File(DIR, name));
            if (dith == null) {
                log.append(name).append("：解码失败\n");
                continue;
            }
            slot++;
            boolean ok = writeStandby(dith, slot);
            dith.recycle();
            log.append(name).append(ok ? (" → standby-" + slot + " 已写入") : "：写入失败").append("\n");
        }
        log.append("完成。按电源键息屏即可看到。");
        return log.toString();
    }

    /** 恢复系统默认：删掉我们写的 standby-N.png（系统回退自己的默认行为） */
    public static String restoreFactory() {
        try {
            File[] fs = new File(OUT_DIR).listFiles();
            int n = 0;
            if (fs != null) {
                for (int i = 0; i < fs.length; i++) {
                    if (fs[i].getName().startsWith("standby-") && fs[i].delete()) {
                        n++;
                    }
                }
            }
            return "已清除 " + n + " 张待机图（系统回到默认息屏画面）";
        } catch (Throwable t) {
            return "清除失败：" + t;
        }
    }

    /** 只清未写的槽（写了 1 张时把 standby-2/3 删掉，防旧图残留） */
    private static void clearSlots(int used) {
        // P60：目录已 chmod 777，App 直写，不再走 su（su 授权弹窗在触摸禁用设备上无法确认）
        for (int s = used + 1; s <= SLOTS; s++) {
            new File(OUT_DIR, "standby-" + s + ".png").delete();
        }
    }

    /**
     * P62：渲染「这张图作为待机图的最终效果」（所见即所得）。
     * 管线 = 降采样解码 → 灰度 → cover 裁剪 W×H（横版 1448×1072）→ 竖版源图自动旋转 90° → FS 抖动 16 级。
     * 浏览器与 apply 共用同一管线，保证"浏览器里看到的 = 息屏显示的"。
     */
    public static Bitmap renderForStandby(File f) {
        Bitmap bmp = load(f);
        if (bmp == null) {
            return null;
        }
        Bitmap gray = toGrayscalePub(bmp);
        bmp.recycle();
        Bitmap fitted = fitPub(gray, W, H);
        gray.recycle();
        if (fitted.getWidth() < fitted.getHeight()) {
            fitted = rotate90Pub(fitted);
        }
        Bitmap dith = floydSteinberg(fitted);
        fitted.recycle();
        return dith;
    }

    /** 降采样解码（目标不超过屏幕两倍，控制内存） */
    public static Bitmap load(File f) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= W && o.outHeight / (sample * 2) >= H) {
                sample *= 2;
            }
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            o2.inPreferredConfig = Bitmap.Config.ARGB_8888;   // FS 抖动需要 8bit 精度
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 灰度（去饱和） */
    public static Bitmap toGrayscalePub(Bitmap src) {
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(src, 0f, 0f, makeGrayPaint());
        return out;
    }

    private static Paint makeGrayPaint() {
        Paint p = new Paint();
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(0f);
        p.setColorFilter(new ColorMatrixColorFilter(cm));
        return p;
    }

    /** P60：逆时针旋转 90°（竖版源图 → 横版待机图） */
    public static Bitmap rotate90Pub(Bitmap src) {
        Bitmap out = Bitmap.createBitmap(src.getHeight(), src.getWidth(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.save();
        c.rotate(-90f);
        c.drawBitmap(src, 0f, -src.getHeight(), new Paint(Paint.FILTER_BITMAP_FLAG));
        c.restore();
        return out;
    }

    /** 居中裁剪 + 缩放到 W×H（cover 模式：填满、裁掉多余——海报不要黑边） */
    public static Bitmap fitPub(Bitmap src, int w, int h) {
        float scale = Math.max(w / (float) src.getWidth(), h / (float) src.getHeight());
        int sw = Math.round(w / scale);
        int sh = Math.round(h / scale);
        int sx = Math.max(0, (src.getWidth() - sw) / 2);
        int sy = Math.max(0, (src.getHeight() - sh) / 2);
        Bitmap crop = Bitmap.createBitmap(src, sx, sy, Math.min(sw, src.getWidth() - sx),
                Math.min(sh, src.getHeight() - sy));
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(crop, null, new android.graphics.RectF(0, 0, w, h),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        if (crop != src) {
            crop.recycle();
        }
        return out;
    }

    /** Floyd-Steinberg 误差扩散到 16 级灰（levels=16：new = round(old/17)*17） */
    private static Bitmap floydSteinberg(Bitmap src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        float[] g = new float[w * h];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int r = (c >> 16) & 0xFF;
            int gr = (c >> 8) & 0xFF;
            int b = c & 0xFF;
            g[i] = (r * 299 + gr * 587 + b * 114) / 1000f;
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float oldv = g[i];
                int nv = Math.round(oldv * 15f / 255f);
                nv = Math.max(0, Math.min(15, nv));
                float newv = 255f * nv / 15f;
                float err = oldv - newv;
                g[i] = newv;
                if (x + 1 < w) {
                    g[i + 1] += err * 7f / 16f;
                }
                if (y + 1 < h) {
                    if (x > 0) {
                        g[i + w - 1] += err * 3f / 16f;
                    }
                    g[i + w] += err * 5f / 16f;
                    if (x + 1 < w) {
                        g[i + w + 1] += err * 1f / 16f;
                    }
                }
            }
        }
        int[] outp = new int[w * h];
        for (int i = 0; i < outp.length; i++) {
            int v = Math.max(0, Math.min(255, Math.round(g[i])));
            outp[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
        }
        return Bitmap.createBitmap(outp, w, h, Bitmap.Config.ARGB_8888);
    }

    /** P60：PNG 直写系统待机图目录（目录已 chmod 777，App 免 su；原 su 路线授权弹窗在触摸禁用设备上走不通） */
    private static boolean writeStandby(Bitmap bmp, int slot) {
        FileOutputStream fos = null;
        try {
            File dir = new File(OUT_DIR);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File out = new File(dir, "standby-" + slot + ".png");
            fos = new FileOutputStream(out);
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.close();
            fos = null;
            return true;
        } catch (Throwable t) {
            return false;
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

    /** 上传入口（Web UI）：把上传的图存进海报文件夹（内容字节） */
    public static File saveUpload(String filename, byte[] data) throws Exception {
        File dir = new File(DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        File out = new File(dir, filename);
        FileOutputStream fos = new FileOutputStream(out);
        fos.write(data);
        fos.close();
        return out;
    }

    /** 从输入流读海报（Web UI 用） */
    public static InputStreamPoster saveUploadStream(String filename, InputStream in) throws Exception {
        File dir = new File(DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        File out = new File(dir, filename);
        FileOutputStream fos = new FileOutputStream(out);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            fos.write(buf, 0, n);
        }
        fos.close();
        return new InputStreamPoster(out);
    }

    /** 上传结果载体 */
    public static final class InputStreamPoster {
        public final File file;

        InputStreamPoster(File f) {
            this.file = f;
        }
    }
}
