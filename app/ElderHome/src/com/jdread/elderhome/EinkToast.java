package com.jdread.elderhome;

import android.app.Activity;
import android.graphics.Color;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 自研「墨水屏通知」（替代 Android Toast / Snackbar）
 *
 * 为什么不用 Toast：4.4 的 Toast 是系统浮层、样式和电子纸不搭，而且会整块重绘。
 * 这里自己画一个：白底 + 黑框、底部居中、1.8 秒后自动消失，只更新一小块区域。
 *
 * 用法：EinkToast.show(activity, "已保存阅读进度");
 */
final class EinkToast {

    private static final long DURATION = 1800L;   // 默认停留（可被设置里的 toast_ms 覆盖）
    private static View current;
    private static final Handler HANDLER = new Handler();
    private static final Runnable DISMISS = new Runnable() {
        public void run() {
            hide();
        }
    };

    private EinkToast() {
    }

    static void show(Activity act, String text) {
        if (act == null || text == null || text.length() == 0) {
            return;
        }
        try {
            ViewGroup root = (ViewGroup) act.findViewById(android.R.id.content);
            if (root == null) {
                return;
            }
            hide();

            LinearLayout box = new LinearLayout(act);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackgroundResource(R.drawable.panel_bg);
            int padX = Ui.dp(act, 20);
            int padY = Ui.dp(act, 12);
            box.setPadding(padX, padY, padX, padY);

            TextView tv = Ui.tv(act, text, Ui.S_ROW, false);
            tv.setSingleLine(false);
            tv.setMaxLines(2);
            tv.setGravity(Gravity.CENTER);
            box.addView(tv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.bottomMargin = Ui.dp(act, 36);
            root.addView(box, lp);
            box.setBackgroundColor(Color.WHITE);
            current = box;

            HANDLER.removeCallbacks(DISMISS);
            HANDLER.postDelayed(DISMISS, duration());
        } catch (Throwable t) {
            // 通知失败不影响主流程
        }
    }

    /** 停留时长：设置里的 toast_ms（夹在 800~5000ms），墨水屏上太短会看不清 */
    private static long duration() {
        try {
            int v = Config.getInt("toast_ms", (int) DURATION);
            return Math.max(800, Math.min(5000, v));
        } catch (Throwable t) {
            return DURATION;
        }
    }

    static void hide() {
        try {
            if (current != null && current.getParent() instanceof ViewGroup) {
                ((ViewGroup) current.getParent()).removeView(current);
            }
        } catch (Throwable t) {
            // ignore
        }
        current = null;
    }
}
