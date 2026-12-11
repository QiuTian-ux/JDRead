package com.jdread.elderhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 统一 UI 规范（墨水屏版）—— **这里的常量就是权威值**（P6 定案）
 *
 * 规范内容（所有页面都必须照这个来，不许各写各的）：
 *   · 字号等级：面包屑 17 / 标题 25 / 行 21 / 说明 19 / 提示 17（S_CRUMB…S_HINT）
 *   · 间距：页面左右 26dp、行高 84dp、行内左右 20dp、行间距 10dp
 *   （P11：用户反馈"提示/设置这些场景字号都非常小"，整档放大 ~17%，行高同步放宽）
 *   · 列表行统一「左标题 + 右状态」：右侧列固定宽度（RIGHT_COL），左边文字多长都不影响它对齐
 *   · 按钮统一黑框：Ui.button（白底黑字黑框，焦点加粗）
 *   · 只有黑白两色，没有动画、没有阴影、没有半透明
 *   · 每个页面固定结构：面包屑（上级 › 本页）→ 页面标题 → 内容 → 底部提示
 *
 * 与旧文档的差异（审计报告 U1/U2 提出过）：阶段 8 的约定写的是「13/22/18/15/13 + 16/56/14/2」，
 * v6.1 在真机上发现太挤，放宽成现在这套值；P6 确认以代码为准，并把这份注释改成与代码一致。
 * **后续改 UI 只改这里一处。**
 */
final class Ui {

    // ---- 字号等级 ----
    static final int S_CRUMB = 17;
    static final int S_TITLE = 25;
    static final int S_ROW = 21;
    static final int S_SUB = 19;
    static final int S_HINT = 17;

    // ---- 间距（v6.1 放宽：原来 16/8/56/2 在墨水屏上偏挤）----
    static final int PAD_X = 26;
    static final int PAD_Y = 14;
    static final int ROW_H = 84;
    static final int ROW_PAD_X = 20;
    static final int ROW_GAP = 10;     // 行之间的空隙
    static final int RIGHT_COL = 210;  // 右侧状态列固定宽度（左标题多长都不影响）
    static final int AUTHOR_COL = 150; // 书架：作者列
    static final int PROGRESS_COL = 120;// 书架：进度列（右对齐）

    private Ui() {
    }

    static int dp(Context c, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }

    static TextView tv(Context c, String text, int size, boolean bold) {
        TextView t = new TextView(c);
        t.setText(text == null ? "" : text);
        t.setTextColor(Color.BLACK);
        t.setTextSize(size);
        t.setIncludeFontPadding(false);
        if (bold) {
            t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        }
        t.setSingleLine(true);
        return t;
    }

    static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /** 页面骨架：竖向 + 统一左右边距 + 白底 */
    static LinearLayout page(Context c) {
        LinearLayout p = vbox(c);
        p.setBackgroundColor(Color.WHITE);
        p.setPadding(dp(c, PAD_X), dp(c, PAD_Y), dp(c, PAD_X), dp(c, PAD_Y));
        return p;
    }

    /** 面包屑：< 上级 / 本页（只是文字，不是按钮；返回一律用返回键） */
    static TextView crumb(Context c, String text) {
        // 面包屑只表示位置，不做成「返回」的样子（返回只认返回键）
        String path = text == null ? "" : text.replace("< ", "").replace(" / ", " › ");
        TextView t = tv(c, path, S_CRUMB, false);
        t.setPadding(0, 0, 0, dp(c, 6));
        return t;
    }

    static TextView pageTitle(Context c, String text) {
        TextView t = tv(c, text, S_TITLE, true);
        t.setPadding(0, 0, 0, dp(c, 14));
        return t;
    }

    static TextView hint(Context c, String text) {
        TextView t = tv(c, text, S_HINT, false);
        t.setSingleLine(false);          // 提示一行放不下就折行，别被静默截断
        t.setMaxLines(2);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(c, 14), 0, 0);
        return t;
    }

    /** 一条分隔线 */
    static View line(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Color.BLACK);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1) / 2));
        lp.topMargin = dp(c, 8);
        lp.bottomMargin = dp(c, 8);
        v.setLayoutParams(lp);
        return v;
    }

    /** 列表行：左标题（占满）+ 右状态（固定宽度、右对齐） */
    static LinearLayout row(Context c, String title, String value) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundResource(R.drawable.row_bg);
        row.setFocusable(false);       // 焦点由列表统一管理，行本身不抢焦点
        row.setPadding(dp(c, ROW_PAD_X), 0, dp(c, ROW_PAD_X), 0);

        TextView t = tv(c, title, S_ROW, false);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        TextView v = tv(c, value, S_ROW, false);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        row.addView(v, new LinearLayout.LayoutParams(dp(c, RIGHT_COL),
                ViewGroup.LayoutParams.MATCH_PARENT));
        return row;
    }

    /** 书架行：书名（自动省略）+ 作者（固定）+ 进度（固定右对齐） */
    static LinearLayout bookRow(Context c, String title, String author, String progress) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundResource(R.drawable.row_bg);
        row.setFocusable(false);
        row.setPadding(dp(c, ROW_PAD_X), 0, dp(c, ROW_PAD_X), 0);

        TextView t = tv(c, title, S_ROW, false);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        TextView a = tv(c, author, S_SUB, false);
        a.setSingleLine(true);
        a.setEllipsize(android.text.TextUtils.TruncateAt.END);
        a.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(a, new LinearLayout.LayoutParams(dp(c, AUTHOR_COL),
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView p = tv(c, progress, S_SUB, false);
        p.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        row.addView(p, new LinearLayout.LayoutParams(dp(c, PROGRESS_COL),
                ViewGroup.LayoutParams.MATCH_PARENT));
        return row;
    }

    /** 分组标题行：加粗小字，上下留白，不可聚焦（长列表分组用，减少「挤」的感觉） */
    static LinearLayout headerRow(Context c, String text) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setFocusable(false);
        box.setPadding(dp(c, ROW_PAD_X), dp(c, 14), dp(c, ROW_PAD_X), dp(c, 4));
        TextView t = tv(c, text, S_SUB, true);
        box.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }


    /** 黑框按钮（页面底部动作按钮用） */
    static Button button(Context c, String text) {
        Button b = new Button(c);
        b.setText(text);
        b.setTextSize(S_ROW);
        b.setTextColor(Color.BLACK);
        b.setBackgroundResource(R.drawable.btn_bg);
        b.setFocusable(true);
        b.setFocusableInTouchMode(false);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 8), dp(c, 10), dp(c, 8), dp(c, 10));
        return b;
    }

    /** 键盘键（WiFi 密码用）：正方形黑框 */
    static TextView key(Context c, String label, int wDp, int hDp) {
        TextView k = tv(c, label, S_ROW, false);
        k.setBackgroundResource(R.drawable.btn_bg);
        k.setFocusable(true);
        k.setFocusableInTouchMode(false);
        k.setGravity(Gravity.CENTER);
        k.setPadding(0, 0, 0, 0);
        k.setLayoutParams(new LinearLayout.LayoutParams(dp(c, wDp), dp(c, hDp)));
        return k;
    }

    /** 长书名省略规则：中文按 2 个单位算，超出就截断加省略号 */
    static String ellipsize(String s, int maxUnits) {
        if (s == null) {
            return "";
        }
        int units = 0;
        int i = 0;
        for (; i < s.length(); i++) {
            int u = (s.charAt(i) > 0x2E80) ? 2 : 1;
            if (units + u > maxUnits) {
                break;
            }
            units += u;
        }
        if (i >= s.length()) {
            return s;
        }
        return s.substring(0, Math.max(1, i - 1)) + "...";
    }


    /** 会画的滑动条：黑框 + 填充块 + 百分比（前光页用） */
    static final class Slider extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private int percent = 0;
        private int max = 100;
        /** P75：鼠标改动后回调（页面用来写回前光节点 + 刷新文字） */
        private OnChange onChange;

        interface OnChange {
            void onChanged(int percent);
        }

        Slider(Context c) {
            super(c);
            paint.setColor(Color.BLACK);
            setBackgroundColor(Color.WHITE);
        }

        void setOnChange(OnChange c) {
            onChange = c;
        }

        /** P75：鼠标按下/拖动/抬起 = 直接定位到该百分比（墨水屏不做连续跟手，MOVE 只更新视觉） */
        @Override
        public boolean onTouchEvent(android.view.MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN
                    || action == android.view.MotionEvent.ACTION_MOVE
                    || action == android.view.MotionEvent.ACTION_UP) {
                int w = Math.max(1, getWidth());
                setPercent((int) Math.round(ev.getX() * 100.0 / w));
                if (onChange != null && action != android.view.MotionEvent.ACTION_MOVE) {
                    onChange.onChanged(percent);
                }
                return true;
            }
            return true;
        }

        void setMax(int m) {
            max = Math.max(1, m);
            invalidate();
        }

        void setPercent(int p) {
            percent = Math.max(0, Math.min(100, p));
            invalidate();
        }

        int percent() {
            return percent;
        }

        int value() {
            return (int) Math.round(percent * max / 100.0);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            int stroke = Math.max(2, h / 12);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            canvas.drawRect(stroke / 2f, stroke / 2f, w - stroke / 2f, h - stroke / 2f, paint);
            paint.setStyle(Paint.Style.FILL);
            int inner = stroke * 2;
            int fillW = (int) ((w - inner * 2) * (percent / 100.0));
            canvas.drawRect(inner, inner, inner + fillW, h - inner, paint);
        }
    }

    /**
     * 列表控件：上下键交给系统移动选中行（保留黑框高亮），
     * 确定键自己处理（不依赖 AbsListView 在触摸模式下的那套判断），长按 3 次重复算长按。
     */
    static final class KeyListView extends android.widget.ListView {

        interface Click {
            void onPick(int position);

            void onHold(int position);
        }

        private Click click;
        /** P75：指针（蓝牙鼠标 / USB 鼠标 / 投屏软件注入的点击）按下时的命中行 */
        private int touchDownPos = android.widget.AdapterView.INVALID_POSITION;
        private long touchDownAt = 0L;
        /** P75v2：最后一次选中的行（触摸模式下框架不画选中框，黑框要自己补；窗口重新拿焦点时也用它恢复） */
        private int touchSel = android.widget.AdapterView.INVALID_POSITION;

        KeyListView(Context c) {
            super(c);
            // 高亮由行自己画（row_bg 的黑框），去掉系统默认的橙色 listSelector（墨水屏上很丑）
            setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            setDrawSelectorOnTop(false);
        }

        void setClick(Click c) {
            click = c;
        }

        /**
         * P75v2：**触摸模式下框架不会给行挂 selected 状态**（tap 之后整个窗口进 touch mode，
         * ListView.setSelection 只改内部位置、不画选中框），所以黑框必须自己"画"到行上
         * —— 行背景 row_bg 响应的是 view 的 selected 状态，手动 setSelected(true) 即可。
         * 同时记住 touchSel：弹窗/切页会吃掉选中状态，窗口重新拿到焦点时补回被点的那行，
         * 否则"点完弹窗关掉后第一个方向键像白按"（实测踩到）。
         */
        private void showSelectionBox(int pos) {
            touchSel = pos;
            try {
                android.view.View v = getChildAt(pos - getFirstVisiblePosition());
                if (v != null) {
                    v.setSelected(true);
                    v.setPressed(false);
                }
            } catch (Throwable t) {
                // ignore
            }
        }

        @Override
        public void setSelection(int position) {
            super.setSelection(position);
            touchSel = position;             // 键路径 / 页面 onShow 都会走这里，统一记账
        }

        @Override
        public void onWindowFocusChanged(boolean hasWindowFocus) {
            super.onWindowFocusChanged(hasWindowFocus);
            if (hasWindowFocus && touchSel != android.widget.AdapterView.INVALID_POSITION
                    && touchSel >= 0 && touchSel < getCount()) {
                setSelection(touchSel);
                showSelectionBox(touchSel);
                invalidate();
            }
        }

        /** P75v5：触摸模式退出时框架把焦点还给列表，但选中态=INVALID（会从 0 起步）。
         *  焦点恢复时用 touchSel 复位选中，让弹层周期后的第一个方向键从「被点的行」继续。
         *  只在框架选中态确实丢失时出手（正常导航时选中态有效 → 本钩子是空操作）。 */
        @Override
        protected void onFocusChanged(boolean gainFocus, int direction, android.graphics.Rect previouslyFocusedRect) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
            if (gainFocus && touchSel >= 0 && touchSel < getCount()
                    && getSelectedItemPosition() < 0) {
                setSelection(touchSel);
            }
        }

        /** P75：上下走位（键路径与鼠标滚轮共用同一份逻辑） */
        private boolean step(int dir) {
            int pos = getSelectedItemPosition();
            if (pos < 0) {
                pos = dir > 0 ? -1 : getCount();
            }
            pos += dir;
            while (pos >= 0 && pos < getCount() && !isItemEnabled(pos)) {
                pos += dir;
            }
            if (pos < 0 || pos >= getCount()) {
                return true;
            }
            setSelection(pos);
            showSelectionBox(pos);           // P75v2：触摸模式下也要能看到黑框
            return true;
        }

        /**
         * P75：让鼠标点得动（本机用户靠蓝牙鼠标操作，之前"有的地方点得动、有的点不动"）。
         *
         * 背景：全工程原本只有「键」一条输入路径（无任何 onTouchEvent），鼠标点击只有在
         * 恰好自带点击路径的系统控件（Button / 有 item listener 的 ListView）上才偶然有效，
         * 而 ListView 的点按不改「选中行」，于是出现"点了 B 行、黑框还在 A 行、再按确定执行的是 A"。
         *
         * 这里的语义是 **触摸 → 按键**（与"禁止按键转触摸"是反方向，不违反硬约定 4）：
         *   按下记下命中行 → 抬起仍在同一行 → 黑框落到该行（setSelection）+ 等价按「确定」(onPick)；
         *   按住 ≥800ms 抬起 = 长按（onHold，取消配对 / 忘记密码那类操作）。
         * 刻意吞掉 ACTION_MOVE：本设备不需要拖拽滚动，也避免系统 touch 逻辑把黑框带跑；
         * 吞掉 ACTION_DOWN 的另一个好处是不进入 touch mode，随后方向键第一下不会被吞掉。
         */
        @Override
        public boolean onTouchEvent(android.view.MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                touchDownPos = pointToPosition((int) ev.getX(), (int) ev.getY());
                touchDownAt = android.os.SystemClock.uptimeMillis();
                return true;
            }
            if (action == android.view.MotionEvent.ACTION_UP) {
                int up = pointToPosition((int) ev.getX(), (int) ev.getY());
                int pos = touchDownPos;
                long held = android.os.SystemClock.uptimeMillis() - touchDownAt;
                touchDownPos = android.widget.AdapterView.INVALID_POSITION;
                if (pos != android.widget.AdapterView.INVALID_POSITION && pos == up
                        && isItemEnabled(pos) && click != null) {
                    setSelection(pos);                  // ① 黑框落到被点的行
                    showSelectionBox(pos);              // ①b P75v2：触摸模式下框架不画选中，自己补
                    requestFocusFromTouch();            // ①c P75v2：触摸模式下把焦点给列表，
                                                        //     否则下一次方向键会被"退出触摸模式"吃掉（实测踩到）
                    invalidate();
                    if (held >= 800L) {
                        click.onHold(pos);              // ② 长按 = 原 onHold 语义
                    } else {
                        click.onPick(pos);              // ③ 单击 = 等价按「确定」
                    }
                }
                return true;
            }
            if (action == android.view.MotionEvent.ACTION_CANCEL) {
                touchDownPos = android.widget.AdapterView.INVALID_POSITION;
                touchDownAt = 0L;
                return true;
            }
            return true;                                 // MOVE 等一律吞掉
        }

        /** P75：鼠标滚轮 = 上下走位（长列表用滚轮比拖拽舒服） */
        @Override
        public boolean onGenericMotionEvent(android.view.MotionEvent ev) {
            if (android.view.MotionEvent.ACTION_SCROLL == ev.getAction()) {
                float v = ev.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL);
                if (v > 0f) {
                    return step(-1);
                }
                if (v < 0f) {
                    return step(1);
                }
            }
            return super.onGenericMotionEvent(ev);
        }

        @Override
        public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
            // P0：键位解析统一问 KeyRouter（这里不再直接比较 KeyCode）
            int action = KeyRouter.actionOf(keyCode);
            boolean pageUp = action == KeyRouter.PAGE_UP;
            boolean pageDown = action == KeyRouter.PAGE_DOWN;
            boolean dpadUp = action == KeyRouter.UP;
            boolean dpadDown = action == KeyRouter.DOWN;
            // P75v4：触摸模式下框架不给列表维护选中态（setSelection 只滚不选；触摸模式退出时
            // 分发到达前 isInTouchMode 已变 false → 不能用 isInTouchMode 判断）。
            // 接管条件=「框架选中态丢失但 touchSel 记着」：接管一次 setSelection 后框架选中态恢复，
            // 后续方向键自动走下面的原生导航
            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN
                    && touchSel >= 0 && getSelectedItemPosition() < 0
                    && (dpadUp || dpadDown || action == KeyRouter.OK)) {
                if (action == KeyRouter.OK) {
                    if (click != null && isItemEnabled(touchSel)) {
                        click.onPick(touchSel);
                    }
                    return true;
                }
                int dir = dpadDown ? 1 : -1;
                int pos = touchSel;
                do {
                    pos += dir;
                } while (pos >= 0 && pos < getCount() && !isItemEnabled(pos));
                if (pos < 0 || pos >= getCount()) {
                    return true;                     // 到头：保持原行（与框架边界行为一致）
                }
                setSelection(pos);
                showSelectionBox(pos);
                invalidate();
                return true;
            }
            // 上下键：自己走位，跳过分组标题这类不可选项（系统默认会把焦点停在标题上，按确定没反应）
            // PageUp/PageDown：外接键盘把 A/D 映射成翻页键后，设置列表里也能上下走
            if (pageUp || pageDown || ((dpadUp || dpadDown) && skipDisabled())) {
                // P75：走位逻辑抽到 step()，与鼠标滚轮共用
                return step((dpadDown || pageDown) ? 1 : -1);
            }
            if (action == KeyRouter.OK) {
                int pos = getSelectedItemPosition();
                if (click != null && pos >= 0) {
                    // 长按判定：按住产生的重复事件，或系统带的「长按」标记（input --longpress 也走这条）
                    boolean hold = event.getRepeatCount() >= 3
                            || (event.getFlags() & android.view.KeyEvent.FLAG_LONG_PRESS) != 0;
                    if (hold) {
                        click.onHold(pos);
                    } else if (event.getRepeatCount() == 0) {
                        click.onPick(pos);
                    }
                }
                return true;
            }
            return super.onKeyDown(keyCode, event);
        }

        private boolean skipDisabled() {
            if (!(getAdapter() instanceof android.widget.ListAdapter)) {
                return false;
            }
            android.widget.ListAdapter a = (android.widget.ListAdapter) getAdapter();
            for (int i = 0; i < a.getCount(); i++) {
                if (!a.isEnabled(i)) {
                    return true;
                }
            }
            return false;
        }

        private boolean isItemEnabled(int pos) {
            if (!(getAdapter() instanceof android.widget.ListAdapter)) {
                return true;
            }
            return ((android.widget.ListAdapter) getAdapter()).isEnabled(pos);
        }

        @Override
        public boolean onKeyUp(int keyCode, android.view.KeyEvent event) {
            if (KeyRouter.actionOf(keyCode) == KeyRouter.OK) {
                return true;      // 已经按下时处理过，抬起吞掉避免重复触发
            }
            return super.onKeyUp(keyCode, event);
        }
    }
}
