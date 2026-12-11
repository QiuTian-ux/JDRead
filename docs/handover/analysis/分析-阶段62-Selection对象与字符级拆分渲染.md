# 阶段62 · Selection 对象 + 字符级拆分渲染（用户三项定案）

> 时间：2026-10-02 00:30 – 01:00
> 用户定案：①Selection 对象必须保存 startOffset/endOffset；②跨行高亮拆分成多个矩形：首行部分区域、中间完整行、末行部分区域；③高光三模式（铅笔线/灰度荧光笔/批注）；④渲染基于字符范围而非 line rect。

---

## 一、Selection 对象（新 Selection.java）

```java
public final class Selection {
    public final int startOffset;   // 字符级起点（含）
    public final int endOffset;     // 字符级终点（排他）
    public int style;               // 1 铅笔线 / 2 灰度荧光笔 / 3 批注
    // 构造时自动归一化（反向标记交换）+ intersects()/sameAs() 辅助
}
```
- `highlights: List<int[]>` → **`List<Selection>`**（TextReaderActivity/Library 全链路迁移）；
- library.json 格式不变（s/e/st），**旧数据自动映射**（旧 1/2/4→荧光笔，3/5→铅笔线）；
- 反向标记语义固化在构造器（"可往前标"）。

## 二、字符级拆分渲染（drawHighlightBands 重写）

跨行选区拆成多个矩形（用户定案的三段式）：
- **首行**：x1 = getPrimaryHorizontal(起点字)，x2 = 版心右缘（**部分区域**）；
- **中间行**：x1 = 版心左缘，x2 = 版心右缘（**完整行**）；
- **末行**：x1 = 版心左缘，x2 = getPrimaryHorizontal(终点字右缘)（**部分区域**）；
- 跨页选区：本页只渲染 [max(start,页首), min(end,页尾)] 的部分（clamp 后自动正确）；
- **三模式**在同一组矩形上绘制：铅笔线（基线+5 细线+微抖）/ 荧光笔（行顶+4..基线+6 灰带圆角 3）/ 批注（页边竖条 w+8 宽 6）。

## 三、连带修复

- `putHighlights` 里 `o.put("st", ...)` **重复两次**（P61 脚本重复插入）——已修；
- 死方法 toggleMark 删除（P56 起无调用方）。

## 四、验证

编译 0 错、装机冒烟 FATAL/ANR 0。**待用户验收**：标一个跨 3 行的选区（荧光笔）看首行部分/中间完整/末行部分三段式；批注模式看页边竖条；铅笔线看抖动。
