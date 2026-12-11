package com.jdread.elderhome;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 统一列表适配器：所有列表页都返回一样的行样式，保证「左标题 右状态」对齐一致。
 *
 * ================== WP-D：convertView 复用 ==================
 *
 * 【以前为什么不复用】
 *   当初的理由是「列表都很短，墨水屏也不滚动翻来翻去，每次给一个干净的行最省心」：
 *   不复用就永远不会出现「上一行的文字/状态残留在这一行」。代价是每进一次长列表
 *   （目录、书库、文件页）都要把可见的十来行整棵 View 树新建一遍，滚动/换页时
 *   持续产生垃圾——墨水屏整屏重绘本来就慢，这段分配是可感延迟的来源之一。
 *
 * 【现在为什么可以复用】
 *   ① 行的结构只由 Ui.headerRow / Ui.row / Ui.bookRow 三个工厂方法决定，一共 3 种；
 *   ② 用 getItemViewType / getViewTypeCount 把这 3 种结构分桶，ListView 的回收池
 *      只会把同一结构的行还回来（详见下面 TYPE_* 的注释），结构不会错配；
 *   ③ 一行里真正随 position 变的只有「文字」和「enabled」两样——颜色/字号/字体/对齐/
 *      单行省略/背景/内外边距都是建行时由 Ui 一次定死的，且在**同一类型内恒定**；
 *   ④ 因此只要把「文字 + enabled」放在建行与复用两条路径的**公共出口**统一重设一遍，
 *      就不存在串行错乱。布局参数（宽高）不重算的理由见 getView 里的注释。
 *
 * 【复用后每次 getView 必须重设的属性清单】（以后改这个类，别漏）
 *   1. 分组标题行（TYPE_HEADER）：标题文字；
 *   2. 普通行（TYPE_ROW）：左标题文字 + 右侧状态文字 + 行的 enabled；
 *   3. 书架行（TYPE_BOOK）：书名 + 作者 + 进度 + 行的 enabled；
 *   4. 选中/焦点黑框：**不要手动设**——由 res/drawable/row_bg.xml 按 state_selected /
 *      state_focused 自己切到 row_focused（白底 + 5dp 黑框），ListView 也会对回收来的行
 *      重新 setSelected(...)，这里一旦自己 setSelected 就会把黑框弄丢；
 *   5. 布局参数 AbsListView.LayoutParams（宽 MATCH_PARENT；高 ROW_H，分组标题是
 *      WRAP_CONTENT）：只在建行时设一次，复用时不重设。
 *   6. 本文件的三种行都没有「按宽度算」的属性：右侧状态列是固定 dp 宽（Ui.RIGHT_COL），
 *      左标题的权重布局（weight=1）由 LinearLayout 在每次 measure 里自行分配，
 *      ellipsize 也在每次 onMeasure 重算——所以复用路径没有需要重新计算的尺寸。
 */
final class RowAdapter extends BaseAdapter {

    static final class Item {
        String title = "";
        String value = "";
        String author = "";
        String progress = "";
        boolean book;         // true = 书架行（书名/作者/进度）
        boolean header;       // true = 分组标题行（加粗、无边框、不可点）
        boolean enabled = true;

        static Item of(String title, String value) {
            Item i = new Item();
            i.title = title;
            i.value = value;
            return i;
        }
    }

    /**
     * 行类型：**结构不同的行绝不能共用 convertView**，否则会出现「把分组标题行（1 个子 View）
     * 当普通行（2 个）用」「把书架行（3 个）当标题用」这种错配。交给 ListView 的回收池
     * 按类型分桶（AbsListView.RecycleBin 用 LayoutParams.viewType 分桶）是唯一可靠的做法。
     */
    private static final int TYPE_HEADER = 0;   // Ui.headerRow：1 个 TextView，高 WRAP_CONTENT
    private static final int TYPE_ROW = 1;      // Ui.row：标题 + 右侧状态
    private static final int TYPE_BOOK = 2;     // Ui.bookRow：书名 + 作者 + 进度
    private static final int TYPE_COUNT = 3;

    /**
     * ViewHolder：挂到行的 tag 上，复用行时不用再 findViewById。
     * 槽位按行类型使用：分组标题只用 title；普通行用 title/value；书架行三个都用。
     */
    static final class Holder {
        TextView title;     // 左标题 / 分组标题
        TextView value;     // 右侧状态（普通行）/ 作者（书架行）
        TextView progress;  // 进度（仅书架行）
    }

    private final Context ctx;
    private final List<Item> items = new ArrayList<Item>();

    RowAdapter(Context ctx) {
        this.ctx = ctx;
    }

    void setItems(List<Item> list) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        notifyDataSetChanged();
    }

    Item item(int position) {
        return (position >= 0 && position < items.size()) ? items.get(position) : null;
    }

    public int getCount() { return items.size(); }
    public Object getItem(int position) { return item(position); }
    public long getItemId(int position) { return position; }

    /** 分组标题不是可选项：让列表跳过它们（否则焦点会停在标题上、确定键没反应） */
    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public boolean isEnabled(int position) {
        Item it = item(position);
        return it != null && !it.header;
    }

    @Override
    public int getViewTypeCount() {
        return TYPE_COUNT;
    }

    @Override
    public int getItemViewType(int position) {
        Item it = item(position);
        if (it == null) {
            // 框架回收时可能用越界位置（如 -1）探路；退回结构最简单的那种，别抛异常
            return TYPE_HEADER;
        }
        if (it.header) {
            return TYPE_HEADER;
        }
        return it.book ? TYPE_BOOK : TYPE_ROW;
    }

    public View getView(int position, View convertView, ViewGroup parent) {
        final Item it = items.get(position);
        final int type = getItemViewType(position);

        Holder h;
        if (convertView == null) {
            // ---- 建行：结构完全交给 Ui 的工厂方法（字号/行高/间距/颜色/背景都由它定死）----
            // 文字先给空串，随后在下面的公共出口统一填，保证「新建」和「复用」走同一段代码。
            LinearLayout row;
            h = new Holder();
            if (type == TYPE_HEADER) {
                row = Ui.headerRow(ctx, "");
                row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                h.title = (TextView) row.getChildAt(0);
            } else if (type == TYPE_BOOK) {
                row = Ui.bookRow(ctx, "", "", "");
                row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, Ui.ROW_H)));
                h.title = (TextView) row.getChildAt(0);
                h.value = (TextView) row.getChildAt(1);
                h.progress = (TextView) row.getChildAt(2);
            } else {
                row = Ui.row(ctx, "", "");
                row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, Ui.ROW_H)));
                h.title = (TextView) row.getChildAt(0);
                h.value = (TextView) row.getChildAt(1);
            }
            row.setTag(h);
            convertView = row;
            // 行高只在建行时设一次：同一类型内是常量（ROW_H 或 WRAP_CONTENT），复用时
            // ListView 会让 LayoutParams 跟着 View 一起回收再挂回去，不必也不能每次重算。
        } else {
            h = (Holder) convertView.getTag();
        }

        // ---- 公共出口：新建的行和复用来的行都必须从这里过一遍 ----
        // 凡是随 position 变化的属性全在下面重设，这是「复用不串行」的唯一保证。
        h.title.setText(text(it.title));
        if (type == TYPE_HEADER) {
            // 分组标题只有一段文字；它不可选中（isEnabled 返回 false），没有 enabled 差异
            return convertView;
        }
        if (type == TYPE_BOOK) {
            h.value.setText(text(it.author));
            h.progress.setText(text(it.progress));
        } else {
            h.value.setText(text(it.value));
        }
        // disabled 行：复用来的行可能是上一行的 enabled，必须每个 position 都重设
        convertView.setEnabled(it.enabled);
        // 黑框（state_selected/state_focused）由 row_bg.xml 自己切，这里不碰
        return convertView;
    }

    /** 与 Ui.tv 的 null 处理保持一致（null 显示为空，而不是 "null"） */
    private static String text(String v) {
        return v == null ? "" : v;
    }
}
