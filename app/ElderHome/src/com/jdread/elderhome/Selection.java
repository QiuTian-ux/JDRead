package com.jdread.elderhome;

/**
 * P62：高光选区对象——字符级 startCharIndex/endCharIndex（end 为排他，即不包含）。
 * 构造时自动归一化（反向标记交换起止，"可往前标"的语义固化在对象里）。
 * style：1 铅笔线 / 2 灰度荧光笔 / 3 批注（页边竖条）。
 */
public final class Selection {

    public final int startCharIndex;      // 选区起始字符索引（全局，含）
    public final int endCharIndex;        // 选区结束字符索引（全局，排他）
    public final int highlightStyle;   // 1 铅笔线 / 2 灰度荧光笔 / 3 批注（持久化属性，重开恢复）

    public Selection(int start, int end, int style) {
        this.startCharIndex = Math.min(start, end);
        this.endCharIndex = Math.max(start, end);
        this.highlightStyle = style;
    }

    /** 与字符偏移区间是否有交集（擦除/命中用） */
    public boolean intersects(int from, int to) {
        return endCharIndex > from && startCharIndex < to;
    }

    /** 是否恰好等于某字符区间+样式（toggle 删除用） */
    public boolean sameAs(int start, int end, int hlStyle) {
        return startCharIndex == Math.min(start, end) && endCharIndex == Math.max(start, end) && this.highlightStyle == hlStyle;
    }
}
