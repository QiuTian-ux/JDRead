package com.jdread.elderhome;

import android.os.Debug;
import android.os.SystemClock;
import android.util.Log;

/**
 * P77：性能埋点 + 改造开关（"改造阶段的调试仪表盘"）
 *
 * 为什么要有这个类：P76 分析（见 交接/分析/分析-阶段76-*）列出的每一条优化，
 * 都必须满足"能单独开关、能量出数字"才有意义 —— 本项目的六轮排版拉锯已经证明
 * "数字 ≠ 观感，但没有数字就没有 A/B"。所以：
 *
 *   ① 所有"纯赚"的优化（零分配、O(L²) 消除、按需统计）**默认开**，且不改行为；
 *   ② 所有"改行为"的优化（整页位图预栅格化、局部刷新）**默认关**，等真机 A/B 后再打开；
 *   ③ 埋点日志只在超过阈值时打一行，正常阅读完全静默（沿用 DSHCRASH/DSHPAGE 的规矩）。
 *
 * 开关都在 /sdcard/.gdos/settings.json 里（改完要 am force-stop 再启动，与 paging_debug 同一套流程）：
 *   perf_log=true       打埋点日志（默认 1）
 *   perf_fastdraw=true  onDraw 零分配 + 西文段 O(L²) 消除（默认 1）
 *   perf_lazystat=true  调试统计按需计算（默认 1）
 *   perf_laycache=true  StaticLayout 复用（默认 1）
 *   perf_bitmap=false   整页位图预栅格化（默认 0，真机验证后再开）
 *   perf_dirty=false    局部 invalidate(Rect)（默认 0）
 *   perf_overlay=false  屏上显示埋点数字（默认 0）
 *   perf_alloc=false    统计每帧分配次数（默认 0，略有开销）
 *
 * 日志 tag：DSHPERF
 */
final class Perf {
    static final String TAG = "DSHPERF";

    // ---------------- 开关 ----------------
    static boolean LOG = true;
    static boolean FASTDRAW = true;
    static boolean LAZYSTAT = true;
    static boolean LAYCACHE = true;
    static boolean BITMAP = false;
    static boolean DIRTY = false;
    static boolean OVERLAY = false;
    static boolean ALLOC = false;

    private static boolean loaded = false;

    /** 从设置里读开关；任何异常都退化为默认值（绝不能因为埋点把阅读搞挂） */
    static void load() {
        try {
            LOG = AppSettings.getBool("perf_log", LOG);
            FASTDRAW = AppSettings.getBool("perf_fastdraw", FASTDRAW);
            LAZYSTAT = AppSettings.getBool("perf_lazystat", LAZYSTAT);
            LAYCACHE = AppSettings.getBool("perf_laycache", LAYCACHE);
            BITMAP = AppSettings.getBool("perf_bitmap", BITMAP);
            DIRTY = AppSettings.getBool("perf_dirty", DIRTY);
            OVERLAY = AppSettings.getBool("perf_overlay", OVERLAY);
            ALLOC = AppSettings.getBool("perf_alloc", ALLOC);
            if (ALLOC && !allocOn) {
                Debug.startAllocCounting();
                allocOn = true;
            }
            loaded = true;
            Log.d(TAG, "开关 " + switches());
        } catch (Throwable t) {
            loaded = true;
        }
    }

    static boolean ready() {
        if (!loaded) {
            load();
        }
        return true;
    }

    static String switches() {
        return "fastdraw=" + b(FASTDRAW) + " lazystat=" + b(LAZYSTAT)
                + " laycache=" + b(LAYCACHE) + " bitmap=" + b(BITMAP)
                + " dirty=" + b(DIRTY) + " overlay=" + b(OVERLAY);
    }

    private static String b(boolean v) {
        return v ? "1" : "0";
    }

    // ---------------- 计时 ----------------
    /** 按下键的时刻（每次 onAction/onKeyDown 入口打一次） */
    private static long tKey = 0L;
    private static long tLayoutDone = 0L;
    private static long tInvalidate = 0L;
    private static long tDrawBegin = 0L;

    static int lastLayoutMs = -1;      // 排版耗时
    static int lastWaitMs = -1;        // 排版完成 → invalidate 之间（本帧 CPU 尾巴）
    static int lastDrawMs = -1;        // onDraw 耗时
    static int lastFrameToDrawMs = -1; // invalidate → onDraw（帧延迟，含等待 VSYNC）
    static int lastChars = 0;          // 本页排版字符数
    static int frames = 0;
    static int slowDraws = 0;
    static int allocCount = -1;        // 每帧分配对象数（perf_alloc=1 时）
    private static boolean allocOn = false;

    static void key() {
        tKey = SystemClock.uptimeMillis();
        tLayoutDone = 0L;
        tInvalidate = 0L;
    }

    static void layoutDone(int chars) {
        lastChars = chars;
        tLayoutDone = SystemClock.uptimeMillis();
        if (tKey > 0) {
            lastLayoutMs = (int) (tLayoutDone - tKey);
        }
    }

    /** 复用缓存命中等"没重排"的情况也要报一声，否则数字会看起来永远是 0 */
    static void layoutReused(int chars) {
        lastChars = chars;
        tLayoutDone = SystemClock.uptimeMillis();
        lastLayoutMs = 0;
    }

    static void invalidated() {
        tInvalidate = SystemClock.uptimeMillis();
        lastWaitMs = (tLayoutDone > 0) ? (int) (tInvalidate - tLayoutDone) : -1;
    }

    static void drawBegin() {
        tDrawBegin = SystemClock.uptimeMillis();
        lastFrameToDrawMs = (tInvalidate > 0) ? (int) (tDrawBegin - tInvalidate) : -1;
        if (ALLOC) {
            try {
                allocCount = Debug.getGlobalAllocCount();
            } catch (Throwable t) {
                allocCount = -1;
            }
        }
    }

    static void drawEnd() {
        lastDrawMs = (int) (SystemClock.uptimeMillis() - tDrawBegin);
        frames++;
        int total = lastDrawMs;
        if (total >= 12) {                       // 单帧 >12ms 值得记一笔（墨水屏上 12ms 已经很显眼）
            slowDraws++;
            if (LOG) {
                Log.d(TAG, "绘制慢 " + line());
            }
        }
        if (ALLOC && allocCount >= 0) {
            try {
                int now = Debug.getGlobalAllocCount();
                allocCount = now - allocCount;
                if (LOG && allocCount > 200) {
                    Log.d(TAG, "分配多 " + allocCount + " 个/帧  " + line());
                }
            } catch (Throwable t) {
                // ignore
            }
        }
    }

    /** 一行把关键数字全带上（便于 PC 侧 grep/解析） */
    static String line() {
        return "layout=" + lastLayoutMs + "ms wait=" + lastWaitMs + "ms draw=" + lastDrawMs
                + "ms 帧延迟=" + lastFrameToDrawMs + "ms 字符=" + lastChars
                + (allocCount >= 0 ? " 分配=" + allocCount : "")
                + " 帧=" + frames + " 慢帧=" + slowDraws;
    }

    /** 屏上覆盖层要显示的文字（perf_overlay=1 时由阅读器画在左上角） */
    static String overlay() {
        return "perf  " + line();
    }

    static void reset() {
        frames = 0;
        slowDraws = 0;
        lastLayoutMs = -1;
        lastWaitMs = -1;
        lastDrawMs = -1;
        lastFrameToDrawMs = -1;
        lastChars = 0;
    }

    /** 手动汇总一次（例如退出阅读时） */
    static void dump(String where) {
        if (!LOG) {
            return;
        }
        Log.d(TAG, "汇总[" + where + "] 帧=" + frames + " 慢帧=" + slowDraws + "  " + line());
    }
}
