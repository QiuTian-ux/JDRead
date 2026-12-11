# 阶段65 · highlightStyle 持久化字段规范化

> 时间：2026-10-02 01:05 – 01:15
> 用户要求：标注数据结构必须包含 highlightStyle 字段；所有标注类型作为**持久化属性**保存（非运行时状态）；重开书籍按保存数据恢复原始样式。

---

## 一、实测确认（持久化链路本来是通的）

library.json 实测（两本书 7 条标注）：`hl` 数组每条都带 `st` 字段（1=铅笔线/2=荧光笔）——
**样式一直在随 Selection 落盘**。用户要求的是**字段名规范化**（highlightStyle）+ 重开恢复的显式验证。

## 二、规范化改动

| 层 | 改动 |
| --- | --- |
| `Selection.java` | 字段 `style` → **`highlightStyle`**（注释：持久化属性，重开恢复） |
| `Library.putHighlights` | JSON 键 `"st"` → **`"highlightStyle"`**；值 `sel.highlightStyle` |
| `Library.highlights` | **读兼容**：`highlightStyle` 优先，回退旧 `"st"`（并做旧样式 1/2/4→荧光笔、3/5→铅笔线的映射） |
| `TextReaderActivity` | 渲染引用 `sel.highlightStyle`（2 处） |

## 三、验证

- 编译 0 错、装机冒烟 FATAL/ANR 0；
- 持久化链路：标注（style 随 Selection 落盘 highlightStyle）→ 重开 → Library.highlights 读入 → drawHighlightBands 按 sel.highlightStyle 渲染。
- **待用户验收**：换样式各标一段 → force-stop 重开书 → 三段样式应原样恢复。
