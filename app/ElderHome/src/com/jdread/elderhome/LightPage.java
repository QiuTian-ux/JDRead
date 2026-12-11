package com.jdread.elderhome;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;


/**
 * 自研前光页（不调用任何第三方亮度 App，直接写系统节点）
 *
 * 节点：/sys/class/backlight/pwm-backlight.0/brightness（0-64，本机该节点 0666，普通 App 可写）
 *
 * 结构：< 设置 / 设备 → 前光 → 滑动条 → 当前亮度 xx% → 提示
 *   方向键调整（左右 ±1%，上下 ±5%），确定保存，返回退出
 */
final class LightPage implements Page, KeyRouter.Host {

    // P5：节点读写统一走 ScreenLight（外壳/息屏接收器/这里只有一份实现）

    private final HomeActivity host;
    private LinearLayout page;
    private Ui.Slider slider;
    private TextView valueView;
    private TextView hintView;
    private int max = 64;
    private int percent = 0;

    LightPage(HomeActivity host) {
        this.host = host;
        build();
    }

    public String title() {
        return "前光";
    }

    public View view() {
        return page;
    }

    private void build() {
        page = Ui.page(host);
        page.addView(Ui.crumb(host, "设置 › 显示 › 前光"));
        page.addView(Ui.pageTitle(host, "前光"));

        slider = new Ui.Slider(host);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(host, 72));
        slp.topMargin = Ui.dp(host, 24);
        slp.bottomMargin = Ui.dp(host, 16);
        slider.setFocusable(true);
        slider.setFocusableInTouchMode(false);
        // P75：鼠标点/拖滑动条 = 直接设亮度（不用先按方向键挪到滑条上）
        slider.setOnChange(new Ui.Slider.OnChange() {
            public void onChanged(int p) {
                percent = p;
                ScreenLight.setValue(slider.value());
                updateText();
            }
        });
        page.addView(slider, slp);

        valueView = Ui.tv(host, "当前亮度 0%", Ui.S_TITLE, true);
        valueView.setGravity(android.view.Gravity.CENTER);
        page.addView(valueView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView note = Ui.tv(host, "0-64 档：0 为关闭前光。左右键微调 1%，上下键粗调 5%。", Ui.S_SUB, false);
        note.setSingleLine(false);
        note.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(host, 12);
        page.addView(note, nlp);

        page.addView(new View(host), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        hintView = Ui.hint(host, "方向键调整 · 确定保存并返回");
        page.addView(hintView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    public void onShow() {
        max = ScreenLight.max();
        int cur = ScreenLight.value();
        if (cur < 0) {
            cur = Config.getInt("light", 0);
        }
        if (cur == 0) {
            int saved = Config.getInt("light", 0);
            if (saved > 0) {
                cur = saved;      // 上次调过就恢复上次的亮度，不用摸黑找
                ScreenLight.setValue(cur);
            }
        }
        slider.setMax(max);
        percent = max <= 0 ? 0 : (int) Math.round(cur * 100.0 / max);
        slider.setPercent(percent);
        updateText();
        slider.requestFocus();
    }

    public boolean onKey(int keyCode, KeyEvent event) {
        return KeyRouter.dispatch(this, keyCode);      // P0：统一走 KeyRouter
    }

    /** 前光场景：左右微调、上下粗调、确定保存；返回由外壳处理 */
    public boolean onAction(int actionCode) {
        int step = 0;
        if (actionCode == KeyRouter.LEFT) {
            step = -1;
        } else if (actionCode == KeyRouter.RIGHT) {
            step = 1;
        } else if (actionCode == KeyRouter.DOWN) {
            step = -5;
        } else if (actionCode == KeyRouter.UP) {
            step = 5;
        } else if (actionCode == KeyRouter.OK) {
            ScreenLight.remember(slider.value());     // P5：记住用户设定的亮度，唤醒时用它恢复
            host.toast("已保存：亮度 " + percent + "%");
            host.back();                              // P14：确定 = 保存并退出
            // 五个键（上下左右确定）里没有返回键 —— 本页必须能用确定退出，
            // 否则用户调完亮度就卡在这一页了（实测踩过）。
            return true;
        }
        if (step != 0) {
            int next = Math.max(0, Math.min(100, slider.percent() + step));
            slider.setPercent(next);
            percent = next;
            ScreenLight.setValue(slider.value());
            updateText();
            return true;
        }
        return false;
    }

    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return false;
    }

    private void updateText() {
        valueView.setText("当前亮度 " + percent + "%（" + slider.value() + "/" + max + "）");
        hintView.setText(percent == 0 ? "前光已关闭 · 方向键调整 · 确定保存并返回"
                : "方向键调整 · 确定保存并返回");
    }


}
