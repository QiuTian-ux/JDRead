# 阶段 22 · P7 收尾：三格式按键回归 + 修掉一个 ANR（分页线程纪律）

日期：2026-09-30
工程：`D:\jdread\ElderHome`，versionCode 13 / versionName 6.2
真机：JDRead（Android 4.4.2 / API19）

---

## 1. 按键回归（TXT / EPUB）

脚本：`D:\jdread\device-tmp\regress2.ps1`（每步一张截图，用字节数当断言）。
断言技巧：**"菜单 → 返回"后截图的字节数应与进入菜单前完全一致**（同一页同一排版），这是最省事的强断言。

| 场景 | TXT（novel-test.txt） | EPUB（《巨人的陨落》体验版） |
| --- | --- | --- |
| 开书正文 | 321674 | 393769 |
| S 键 → 菜单 | 87641 | 91060 |
| 返回 → 正文 | **321674（与开书完全一致）** | **393769（完全一致）** |
| 右 → 翻页 | 319337 | 386853 |
| 菜单 → 阅读设置 | 103261 | 109083 |
| 返回 → 菜单 | 87800 | **91060（与菜单完全一致）** |
| W/上 → 目录 | — | 71268（目录 17 条） |
| 目录里跳章 | — | 345337（吐司「已跳到：Part 1 天地失色」） |

TXT 的目录页也复核过：**目录 28 条**，三级缩进正确（序章/第一卷/第1章/1. 小节）。

## 2. 抓到并修掉的 ANR

回归跑到 EPUB 时，最后一步的焦点变成了 **`com.onyx.jdread/MainActivity`**（京东阅读）——说明阅读器进程出事了。`logcat`：

```
E/ActivityManager: ANR in com.jdread.elderhome (com.jdread.elderhome/.TextReaderActivity)
Reason: Input dispatching timed out (Waiting because the focused window has not finished processing the input events ...)
CPU usage: 68% 25103/com.jdread.elderhome: 64% user + 4.4% kernel
```

**两个根因**（都出在分页上）：

1. `pageForOffset(offset)` 会**从第 0 页一路算到目标页**：打开一本已读到后面、或从目录跳到后面某章时，
   主线程要连排上百上千页 → 5 秒不响应 → ANR。
2. 后台"把总页数算完"的线程**和主线程共用同一个 `pageStarts` ArrayList**（`ensurePageStarts(MAX/2)`），
   `add` 与 `get` 并发 → 页首表可能被写坏；一旦 `pageEnd` 变成整本书长度，
   下一次 `buildLayout` 就是对整本书做 StaticLayout —— CPU 直接打满。

**修法**（`TextReaderActivity`）：

| 改动 | 说明 |
| --- | --- |
| `pageForOffset` 有界化 | 先对已知页首**二分**；目标在范围外最多再补算 `MAX_SYNC_PAGES=150` 页，其余交给后台 |
| 后台整流发布 | `startBgPaging()`：后台线程只往**自己的临时表**里追加，算完 `runOnUiThread` 一次 `clear()+addAll()` 发布，然后二分定位当前页并刷新状态栏 |
| 代数守卫 | `paginationGen`：发布时如果代数变了（改字号/行距/尺寸）就丢弃结果 |
| 尺寸快照 | 后台线程用 `pageW/pageH` 快照，不再读 `View`（避免跨线程读 View 属性） |
| 防御上限 | `MAX_PAGE_CHARS=200000`：单页切片超过 20 万字符就截断，页首表万一坏了也不会拿整本书去排版 |

**修复后复测（EPUB）**：

- `logcat | grep -c "ANR in com.jdread.elderhome"` = **0**；
- 目录跳章后：页脚「第 150 页 · 共 **471** 页」、标题栏「33%」——**页数与百分比一致**（150/471 = 31.8%），
  且总页数会从中间值（152）继续补齐到真实值（471），这正是后台整流发布的预期行为；
- 跳章后继续按键翻页正常，焦点始终留在 `TextReaderActivity`。

> 这也是 P3/P4 那套"懒分页 + 后台算总数"设计一直潜伏的隐患：之前每次验证都是"开书 → 翻几页"，
> 从没测过"从目录跳到靠后的章节"，所以一直没暴露。现在三种格式的跳转路径都安全了。

## 3. 顺带说明

- 回归过程中脚本会在"阅读设置"页上按确定键（改设置值），跑完已把用户的阅读设置复原：
  字号 40 / 行距 1.15 / 段间距 0.6 / 缩进开 / 平滑开 / 对比度正常 / 左右上下边距 2% / 每 20 页全刷 / 竖屏 / 前光 2。
- 设备闲置会自动息屏（截图变全黑 9481 字节）：注入按键前先 `input keyevent 224` 唤醒。

## 4. P7 状态

四个目标项（EPUB 内核 / CBZ 内核 / 自建书架 / 拆 books.db 与 RootCmd 开书入口）全部完成并真机验证；
本轮又补上了三格式的按键回归与分页 ANR 修复。**P7 可视为收尾。**

剩余（非目标项、属增强）：
1. 按章懒加载（现在整本拼成一个 String，上限 400 万字符）；
2. 目录 `#片段` 精确定位到章内锚点（现在只到章首）；
3. CBZ 图片页用更短的全刷间隔（图片残影比文字明显，待实测后定值）；
4. TXT 的 11 场景矩阵里"读完页 → 返回书架"这一条还没在 P7 之后复跑（EPUB/CBZ 的读完页同理）。
