package com.jdread.elderhome;

/**
 * P76 / T0-1：整页位图预栅格化缓存（把"排好版的整页"存成 Bitmap，翻页只 drawBitmap）
 *
 * ── 为什么要它 ────────────────────────────────────────────────────────────────
 * 这台 JDRead（Android 4.4.2 / API19，6 寸墨水屏 1072×1448）只有自绘的 ReaderView
 * 画整页文字。每翻一页都要在主线程重建 StaticLayout（实测 27–45ms），再逐字重绘整页；
 * 而 **4.4 没有 RenderThread**，栅格化只能压在 UI 线程上 —— 键按下到画面更新之间
 * 全被这段 CPU 占满，观感就是"翻页卡一下"。
 *
 * 对策：把已经排好版的整页提前渲染成一张 Bitmap 缓存起来，翻页命中时只做一次
 * drawBitmap（RGB_565、整页拷贝，远快于重建文字布局 + 逐字 drawText）。
 * 这是 P76 分析里收益最高、风险也最需要真机确认的一项（见 交接/分析/分析-阶段76-*）。
 *
 * ── 默认关闭 ─────────────────────────────────────────────────────────────────
 * 设备未接线，本项**无法在真机上验证**，所以默认关闭，由 {@link Perf#BITMAP} 门控：
 * 只有当调用方确认 Perf.BITMAP==true 时才走 begin/commit/get 这套流程，
 * 否则完全退回原来的"每页重建 StaticLayout"路径 —— 关掉后本类要么不被调用，
 * 要么 begin() 直接返回 null，调用方必须据此退化。本类自己不做任何"偷偷开启"。
 *
 * ── 怎么开（真机 A/B）─────────────────────────────────────────────────────────
 *   ① /sdcard/.gdos/settings.json 里加 "perf_bitmap": 1
 *   ② adb shell am force-stop com.jdread.elderhome   （改开关必须重启进程才生效）
 *   ③ 重启后正常翻几十页；对照组把 perf_bitmap 改回 0，同样 force-stop 重来
 *
 * ── 怎么验收 ─────────────────────────────────────────────────────────────────
 *   · Perf.line() 里的 draw=xxms：开启后命中页的 onDraw 应显著低于未开启（目标 <10ms）
 *   · PageBitmapCache.stats()："命中=h 未命中=m 页数=n 占用≈xMB 命中率=r%"：
 *     连续向后翻页时命中率应迅速爬高、页数稳定在 MAX_PAGES=3、占用≈3~6MB 不增长
 *   · 兜底看 logcat：一旦出现 DSHPERF "位图缓存 OOM，已停用" 说明内存吃紧，应关掉本项
 *
 * ── 设计约束（都是硬要求）────────────────────────────────────────────────────
 *   · RGB_565：白底黑字，一页 1072×1448×2B ≈ 3.1MB，比 ARGB_8888 省一半；不用 ALPHA_8
 *   · 只缓存 3 页，LRU 淘汰；淘汰/放弃的位图进小池复用，避免反复分配 3MB 触发 GC
 *   · 所有 createBitmap 都 try/catch OutOfMemoryError（不是 Exception），OOM 即停用可退化
 *   · 只存 Bitmap，不持有 View/Canvas 引用，避免泄漏
 */
final class PageBitmapCache {

    /** 日志沿用埋点统一 tag，便于 PC 侧 grep */
    private static final String TAG = "DSHPERF";

    /** 最多缓存 3 页（≈9.3MB 正文 + 池，6 寸机可接受） */
    private static final int MAX_PAGES = 3;
    /** 复用池上限，同样 3 个，避免频繁分配/回收 3MB 位图 */
    private static final int POOL_MAX = 3;

    private PageBitmapCache() {
    }

    // ---------------- 页面尺寸 ----------------
    private static int W = 0;
    private static int H = 0;

    // ---------------- 状态（全部要求单线程访问：只在主线程用）----------------
    /** pending：正在渲染、尚未 commit 的那一页 */
    private static android.graphics.Bitmap pending = null;
    private static String pendingKey = null;

    /** 已完成页：accessOrder=true 的 LinkedHashMap 自己就是 LRU（最近访问的排最后） */
    private static final java.util.LinkedHashMap COMPLETED =
            new java.util.LinkedHashMap<String, android.graphics.Bitmap>(8, 0.75f, true) {
                protected boolean removeEldestEntry(java.util.Map.Entry eldest) {
                    if (size() > MAX_PAGES) {
                        // 淘汰最久未用的那一页；不立刻 recycle，交给池等下次复用
                        Object v = eldest.getValue();
                        if (v instanceof android.graphics.Bitmap) {
                            PageBitmapCache.putToPool((android.graphics.Bitmap) v);
                        }
                        return true;
                    }
                    return false;
                }
            };

    /** 复用池（纯 Bitmap，不含 View/Canvas）；尺寸固定与当前 W×H 一致 */
    private static final java.util.ArrayList POOL = new java.util.ArrayList();

    /** 一次 OOM 后本进程内永久停用，之后 begin 直接返回 null 让调用方退化 */
    private static boolean disabled = false;

    // ---------------- 统计（invalidateAll 时清零）----------------
    private static int hits = 0;
    private static int misses = 0;

    // ================= 契约 API =================

    /** 页面尺寸（像素）；尺寸变化 → 全部清空（含复用池，旧尺寸位图作废） */
    static void setSize(int w, int h) {
        if (w == W && h == H) {
            return;                       // 没变就不动，调用方可以每页无脑调
        }
        W = w;
        H = h;
        recyclePool();                    // 旧尺寸的池先作废
        clearAll(false);                  // 完成表/pending 直接回收（不池化，尺寸对不上）
    }

    /** 命中"已完成页" → 返回位图；否则 null（并计一次未命中） */
    static android.graphics.Bitmap get(String key) {
        if (disabled || key == null) {
            return null;
        }
        android.graphics.Bitmap b = (android.graphics.Bitmap) COMPLETED.get(key);
        if (b != null && !b.isRecycled()) {
            hits++;
            return b;
        }
        misses++;
        return null;
    }

    /**
     * 未命中 → 返回一块"已填白、可写"的位图并登记为 pending；分配失败返回 null。
     * 若已有未 commit/abort 的 pending，先 abort 它（一个时刻只允许一个 pending）。
     */
    static android.graphics.Bitmap begin(String key) {
        if (disabled || key == null || W <= 0 || H <= 0) {
            return null;
        }
        // ① 前一个 pending 没收尾 → 丢掉
        if (pending != null) {
            abort();
        }
        // ② 若该 key 之前已完成，先摘掉（其位图进池，很可能马上又被下面取回来复用）
        Object old = COMPLETED.remove(key);
        if (old instanceof android.graphics.Bitmap) {
            putToPool((android.graphics.Bitmap) old);
        }
        // ③ 先看池，没有再分配
        android.graphics.Bitmap bmp = takeFromPool();
        if (bmp == null) {
            try {
                bmp = android.graphics.Bitmap.createBitmap(W, H,
                        android.graphics.Bitmap.Config.RGB_565);
            } catch (OutOfMemoryError e) {
                // 注意：这里必须是 OutOfMemoryError，不是 Exception
                disable();
                return null;
            }
        }
        if (bmp == null) {
            return null;
        }
        // ④ 整块填白（笔迹/上一页残留全部盖掉）
        try {
            android.graphics.Canvas c = new android.graphics.Canvas(bmp);
            c.drawColor(android.graphics.Color.WHITE);
        } catch (Throwable t) {
            // 填白失败：这张位图不可信，回池并退化
            putToPool(bmp);
            return null;
        }
        pending = bmp;
        pendingKey = key;
        return bmp;
    }

    /** 渲染完成 → 把 pending 移入完成表，之后 get(该 key) 可命中 */
    static void commit(String key) {
        if (pending == null || pendingKey == null) {
            return;
        }
        COMPLETED.put(pendingKey, pending);   // put 内可能触发 LRU 淘汰（被淘汰者进池）
        pending = null;
        pendingKey = null;
    }

    /** 放弃当前 pending（渲染失败 / 尺寸不符 / 被新一页顶掉）→ 位图回池 */
    static void abort() {
        if (pending != null) {
            putToPool(pending);
        }
        pending = null;
        pendingKey = null;
    }

    /** 版面 / 设置 / 换书变化 → 全部丢弃（位图尺寸未变，可继续复用，故进池） */
    static void invalidateAll() {
        clearAll(true);
    }

    /** 释放全部（退出阅读）→ 连池一起回收；statistics 清零 */
    static void release() {
        clearAll(true);
        recyclePool();
    }

    /** 一行埋点文本："命中=h 未命中=m 页数=n 占用≈xMB 命中率=r%" */
    static String stats() {
        try {
            int pages = COMPLETED.size();
            int live = pages + (pending != null ? 1 : 0) + POOL.size();
            long bytes = (long) live * (long) W * (long) H * 2L;   // RGB_565 = 2B/px
            long mb = (bytes + 524288L) / 1048576L;                // 四舍五入到 MB
            int total = hits + misses;
            String rate = total > 0 ? (hits * 100 / total) + "%" : "-";
            return "命中=" + hits + " 未命中=" + misses + " 页数=" + pages
                    + " 占用≈" + mb + "MB 命中率=" + rate
                    + (disabled ? " (已停用OOM)" : "");
        } catch (Throwable t) {
            return "命中=" + hits + " 未命中=" + misses + " 页数=? 占用≈?MB";
        }
    }

    // ================= 内部 =================

    /** 清空 pending + 完成表；toPool=true 时位图进池复用，false 时直接回收（尺寸已变） */
    private static void clearAll(boolean toPool) {
        if (pending != null) {
            if (toPool) {
                putToPool(pending);
            } else {
                recycleQuietly(pending);
            }
            pending = null;
            pendingKey = null;
        }
        try {
            java.util.Iterator it = COMPLETED.values().iterator();
            while (it.hasNext()) {
                Object v = it.next();
                if (v instanceof android.graphics.Bitmap) {
                    if (toPool) {
                        putToPool((android.graphics.Bitmap) v);
                    } else {
                        recycleQuietly((android.graphics.Bitmap) v);
                    }
                }
            }
            COMPLETED.clear();
        } catch (Throwable t) {
            // ignore
        }
        hits = 0;
        misses = 0;
    }

    private static android.graphics.Bitmap takeFromPool() {
        while (POOL.size() > 0) {
            Object o = POOL.remove(POOL.size() - 1);
            if (o instanceof android.graphics.Bitmap) {
                android.graphics.Bitmap b = (android.graphics.Bitmap) o;
                if (!b.isRecycled()) {
                    return b;
                }
            }
        }
        return null;
    }

    private static void putToPool(android.graphics.Bitmap b) {
        if (b == null || b.isRecycled()) {
            return;
        }
        if (POOL.size() >= POOL_MAX || POOL.contains(b)) {
            recycleQuietly(b);
            return;
        }
        POOL.add(b);
    }

    private static void recyclePool() {
        for (int i = 0; i < POOL.size(); i++) {
            Object o = POOL.get(i);
            if (o instanceof android.graphics.Bitmap) {
                recycleQuietly((android.graphics.Bitmap) o);
            }
        }
        POOL.clear();
    }

    /** recycle 本身也可能抛（极端情况下），一律吞掉 */
    private static void recycleQuietly(android.graphics.Bitmap b) {
        try {
            if (b != null && !b.isRecycled()) {
                b.recycle();
            }
        } catch (Throwable t) {
            // ignore
        }
    }

    /** OOM 兜底：停用 + 清空池 + 放弃 pending；完成表里的图仍在屏上使用，不动 */
    private static void disable() {
        disabled = true;
        abort();
        recyclePool();
        try {
            android.util.Log.w(TAG, "位图缓存 OOM，已停用");
        } catch (Throwable t) {
            // ignore
        }
    }
}
