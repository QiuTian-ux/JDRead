# 阶段68 · Token 分段绘制（西文段 kerning 保留）

> 时间：2026-10-02 01:15 – 01:40
> 用户报告四项混排问题：①基线错位 ②字母间距异常（过紧/过松）③混排后整行偏移 ④标点贴近错误字符。
> **根因**：逐字符 drawText **丢失字体 kerning**（字偶距）——每字母独立画，"To"/"We"/"Av" 的 kerning pair 全失效 → 间距异常；且逐字符 advance 累计 ≠ 整段 measureText → 行宽偏差 → 均摊错位。
> **底层确认**：自研 ReaderCore（StaticLayout 仅断行 + Canvas 绘制）——能从根解决 ✓。

---

## 一、实现（drawGroupLines 主循环重写为 Token 分段）

**段分类**：连续 **Latin/数字/半角符号/段内空格** = 西文段（isWestToken）；CJK/全角标点 = 逐字。

| Token 类型 | 绘制方式 | 效果 |
| --- | --- | --- |
| **西文段** | **整段一次 drawText**（t, k, segEnd）——字体 kerning/连字完整保留 | 字母间距均匀（K. Germer 的句点间距正常）✓ |
| CJK/全角标点 | 逐字（punctShift + mixedKern 微调 + 拉伸） | 中文排版规则 ✓ |

- 段宽 `paint.measureText(t, k, segEnd)` 整段实测（真实 glyph advance）；
- 西文段内字符的 glyph 缓存用**前缀测量**（`measureText(t, k, o)`）——高光定位/光标框字符级精确；
- 段末间隙拉伸按字符级 stretch 判定（空格邻接 ✓）。

## 二、验证（第 11 页）

- **Christopher / K. Germer 词内间距均匀**（kerning 保留——逐字绘制的散乱感消失）✓
- 中英混排衔接、既有高光、两端对齐不受影响 ✓
- FATAL/ANR 0 ✓

## 三、快照

`backups/src-20261002-01xxxx`（P68 版）。
