package com.jdread.elderhome;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 通用列表页：设置中心的二级/三级页都由它渲染，保证版式完全一致。
 *
 * 每行统一「左标题 + 右状态」，右侧列固定宽度；
 * 上下选择、左右调值（交给外部 Action 处理）、确定执行（也走 Action）。
 */
final class ListPage implements Page, KeyRouter.Host {

    interface Action {
        /** dir：0 = 确定键，-1 = 左键，1 = 右键 */
        void run(ListPage page, int position, int dir);
    }

    private final HomeActivity host;
    private final String crumb;
    private final String pageTitle;
    private final String baseHint;
    private final Action action;
    private final List<RowAdapter.Item> items = new ArrayList<RowAdapter.Item>();

    private LinearLayout page;
    private Ui.KeyListView list;
    private RowAdapter adapter;
    private TextView hintView;
    private int keepRow = 0;
    /** 5 键操作（只有上下左右+确定，没有返回键）：本页首行插一行「← 返回上一级」 */
    private Runnable backAction;

    ListPage(HomeActivity host, String crumb, String pageTitle, String baseHint, Action action) {
        this.host = host;
        this.crumb = crumb;
        this.pageTitle = pageTitle;
        this.baseHint = baseHint;
        this.action = action;
        build();
    }

    public String title() {
        return pageTitle;
    }

    public View view() {
        return page;
    }

    ListPage add(String title, String value) {
        items.add(RowAdapter.Item.of(title, value));
        return this;
    }

    ListPage clear() {
        items.clear();
        if (backAction != null) {
            items.add(RowAdapter.Item.of("← 返回上一级", "确定键"));
        }
        return this;
    }

    /**
     * 装上「返回」行：插在本页最前面，行号对页面自己的 Action 透明（分发时统一减 1），
     * 这样所有 builder 的 position 语义不用改；默认选中第一行正文（按一下上就到返回）。
     */
    void installBack(final Runnable onBack) {
        if (backAction != null || onBack == null) {
            return;
        }
        backAction = onBack;
        items.add(0, RowAdapter.Item.of("← 返回上一级", "确定键"));
        if (hintView != null) {
            hintView.setText(baseHint + " · 返回上一级在首行");
        }
    }

    private boolean isBackRow(int row) {
        return backAction != null && row == 0;
    }

    private int contentRow(int row) {
        return backAction == null ? row : row - 1;
    }


    /** 统一的执行入口：首行是「返回」就走返回，其余按内容行号交给页面 Action */
    private void pick(int position, int dir) {
        keepRow = position;              // P75v4：弹层关闭后 apply() 按 keepRow 恢复焦点，
                                         // 否则 touch mode 下 getSelectedItemPosition()=-1 → 焦点跳回首行
        if (isBackRow(position)) {
            backAction.run();
            return;
        }
        if (action != null) {
            action.run(this, contentRow(position), dir);
        }
    }

    private void build() {
        page = Ui.page(host);
        page.addView(Ui.crumb(host, crumb));
        page.addView(Ui.pageTitle(host, pageTitle));

        adapter = new RowAdapter(host);
        list = new Ui.KeyListView(host);
        list.setBackgroundColor(android.graphics.Color.WHITE);
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(host, Ui.ROW_GAP));
        list.setAdapter(adapter);
        list.setFocusableInTouchMode(true);
        list.setClick(new Ui.KeyListView.Click() {
            public void onPick(int position) {
                pick(position, 0);
            }

            public void onHold(int position) {
                pick(position, 0);
            }
        });
        page.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        hintView = Ui.hint(host, baseHint);
        page.addView(hintView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** 数据变了就调它（会自动保持当前选中行） */
    void apply() {
        int sel = list.getSelectedItemPosition();
        if (sel < 0) {
            sel = keepRow;
        }
        if (backAction != null && sel <= 0 && items.size() > 1) {
            sel = 1;          // 默认停在第一行正文上（返回行按一下「上」就到）
        }
        adapter.setItems(items);
        if (sel >= 0 && sel < items.size()) {
            list.setSelection(sel);
            list.requestFocusFromTouch();   // P75v4：触摸模式下 setSelection 平台级不生效（只滚不选），
                                            // 把触摸焦点交给列表（它 focusableInTouchMode）→
                                            // 弹层关闭后的第一个方向键由列表接管、从 keepRow 走位
        }
        keepRow = sel;
    }

    int selected() {
        int sel = list.getSelectedItemPosition();
        return sel < 0 ? 0 : sel;
    }

    public void onShow() {
        apply();
        list.setFocusableInTouchMode(true);
        list.setSelection(keepRow);
        list.requestFocus();
        list.requestFocusFromTouch();
    }

    public boolean onKey(int keyCode, KeyEvent event) {
        return KeyRouter.dispatch(this, keyCode);     // P0：按键解析统一交给 KeyRouter
    }

    /** 场景语义：列表页只认上下移动、左右调值、确定执行；返回由外壳处理 */
    public boolean onAction(int actionCode) {
        int row = selected();
        switch (actionCode) {
            case KeyRouter.UP:
            case KeyRouter.PAGE_UP:
                move(-1);
                return true;
            case KeyRouter.DOWN:
            case KeyRouter.PAGE_DOWN:
                move(1);
                return true;
            case KeyRouter.LEFT:
                pick(row, -1);
                return true;
            case KeyRouter.RIGHT:
                pick(row, 1);
                return true;
            case KeyRouter.OK:
                pick(row, 0);
                return true;
            default:
                return false;
        }
    }

    /** 移动选中行（自动跳过分组标题这类不可选项） */
    private void move(int dir) {
        int pos = list.getSelectedItemPosition();
        if (pos < 0) {
            pos = dir > 0 ? -1 : list.getCount();
        }
        pos += dir;
        while (pos >= 0 && pos < list.getCount() && !isEnabledAt(pos)) {
            pos += dir;
        }
        if (pos < 0 || pos >= list.getCount()) {
            return;
        }
        list.setSelection(pos);
        keepRow = pos;
    }

    private boolean isEnabledAt(int pos) {
        android.widget.ListAdapter a = (android.widget.ListAdapter) list.getAdapter();
        return a == null || a.isEnabled(pos);
    }

    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return false;
    }
}
