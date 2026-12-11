package com.jdread.elderhome;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;

/**
 * 刷新控制器（P5）：全系统只在这里决定「什么时候做一次全屏刷新」。
 *
 * 残影根因（分析-阶段76 修正后）：
 *   ① 不能写 /sys/class/graphics/fb0/blank —— 以前试过，显示会乱；
 *   ② `refresh_screen` 广播**是框架往外发的信号**，不是稳定的 App 入口：Onyx 框架自己的
 *      PhoneWindowHelper.fullRefreshScreen() 内部也是 sendBroadcast("refresh_screen") 发给它自己的接收者，
 *      规则/时机由系统掌握，第三方 App 主动发它当年实测无效（方向搞反了）。**保留这两个广播只为兼容别的机型**，
 *      在本机不再指望它。
 *   ③ 真正的全刷入口是 Onyx 私有 API（framework.jar 里的 android.onyx.ViewUpdateHelper.applyGCOnce() 等），
 *      不在公开 SDK 里，只能反射 —— 见 EpdProbe。本类先试 EpdProbe，成功即返回，失败才退化到铺黑。
 *   ④ 系统级「每 N 次屏幕更新自动全刷一次」是 `auto_refresh_press_times`（默认 5），设置页已开放。
 *
 * 兜底方案（EpdProbe 全失败时）仍是实打实能看见的整屏重画：铺一层纯黑 → 立刻去掉 → 原画面重新绘制，
 * 面板必须把整屏更新一遍（Kindle 翻页时闪一下黑就是同一个道理）。不写任何内核节点。
 */
final class RefreshController {

    private static final long FLASH_MS = 180L;

    /** 是否走 EPD 通道（默认开）。设为 0/false 可强制走老的铺黑方案，便于真机 A/B 对比。 */
    private static final String KEY_USE_EPD = "refresh_use_epd";

    private static boolean useEpd() {
        return AppSettings.getBool(KEY_USE_EPD, true);
    }

    private int pageCount = 0;

    /** 翻页计数：开启「自动重绘」且到达间隔时整屏重画一次（默认关闭，尊重「不要自动刷屏」的约定） */
    void onPageTurn(Activity act) {
        onPageTurn(act, 0);
    }

    /**
     * 同上，但可以指定间隔。
     * P7：图片页（CBZ 漫画）残影比文字明显得多，翻一页就该整屏重画一次，所以阅读器在 CBZ 模式下传 1；
     * 仍然只在「自动重绘」打开时生效 —— 关着的时候一切照旧，不偷偷刷屏。
     */
    void onPageTurn(Activity act, int overrideEvery) {
        if (!AppSettings.getBool("auto_repaint", false)) {
            return;
        }
        int every = overrideEvery > 0 ? overrideEvery
                : Config.getInt(Config.KEY_REFRESH_EVERY, 15);
        if (every <= 0) {
            return;
        }
        pageCount++;
        if (pageCount >= every) {
            pageCount = 0;
            fullRefresh(act);
        }
    }

    /** 画面整体切换（进睡眠屏、退出阅读）后清一次残影 —— 同样只在开了自动重绘时做 */
    void onScreenSwitch(Activity act) {
        pageCount = 0;
        if (AppSettings.getBool("auto_repaint", false)) {
            fullRefresh(act);
        }
    }

    static void fullRefresh(final Activity act) {
        if (act == null) {
            return;
        }
        // ① 框架广播：注意方向 —— `refresh_screen` 是 Onyx 框架往外发的信号，不是给 App 的稳定入口；
        //    这里保留发送只为兼容别的机型，在本机实测无效，不作为成功条件。
        try {
            act.sendBroadcast(new Intent("refresh_screen"));
            act.sendBroadcast(new Intent("android.intent.action.REFRESH_SCREEN"));
        } catch (Throwable t) {
            // ignore
        }
        // ② 先试 Onyx EPD 通道（反射，全失败返回 false，绝不抛异常）；成功就不再铺黑
        if (useEpd() && EpdProbe.fullRefresh(act)) {
            return;
        }
        // ③ 兜底：整屏闪黑再还原 = 应用层能发出的最强整屏重绘信号
        flashScreen(act);
    }

    /**
     * 供设置页「一键全屏刷新」和「进入首页后强制刷一次」用：
     * 与 fullRefresh 同逻辑（先 EPD 后兜底），但额外承担一次 EPD 探测日志（dumpToLog 内部只打一次）。
     * 返回 true 表示走了 EPD 通道，false 表示退化为铺黑。
     */
    static boolean forceFullRefresh(Activity act) {
        if (act == null) {
            return false;
        }
        boolean epd = useEpd() && EpdProbe.fullRefresh(act);
        if (!epd) {
            flashScreen(act);                 // 兜底：整屏闪黑再还原
        }
        EpdProbe.dumpToLog();                 // 探测日志只打一次；放在 fullRefresh 之后，a2/gc 才能读到已缓存的 Context
        return epd;
    }

    private static void flashScreen(final Activity act) {
        try {
            ViewGroup root = (ViewGroup) act.findViewById(android.R.id.content);
            if (root == null || root.getChildCount() == 0) {
                return;
            }
            final View cover = new View(act);
            cover.setBackgroundColor(Color.BLACK);
            cover.setFocusable(false);
            root.addView(cover, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            cover.postDelayed(new Runnable() {
                public void run() {
                    try {
                        ViewGroup p = (ViewGroup) cover.getParent();
                        if (p != null) {
                            p.removeView(cover);
                        }
                        act.getWindow().getDecorView().invalidate();
                    } catch (Throwable t) {
                        // ignore
                    }
                }
            }, FLASH_MS);
        } catch (Throwable t) {
            // 刷屏失败不影响使用
        }
    }
}
