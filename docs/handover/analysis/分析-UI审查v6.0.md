# ElderHome 墨水屏按键 UI 审查报告 v6.0

- **审查对象**：`D:\jdread\ElderHome\`（`Ui.java` / `HomeActivity.java` / `ListPage.java` / `WifiPage.java` / `BluetoothPage.java` / `LightPage.java` / `ReaderSettingsPage.java` / `RowAdapter.java` / `Page.java` + `res/*`）
- **审查方式**：纯静态读取源码与资源。**未修改任何文件、未运行 adb、未构建、未接触设备。**
- 版本：`AndroidManifest.xml:5` → `versionName=6.0`（注：`Ui.java:35` 的注释自称 v6.1 间距，见 §2.4-A）

> ## ⚠️ 前提声明：审查期间代码正在被并发修改
>
> 本次审查过程中（约 20:36–20:39）磁盘上的源码被改动了：
>
> | 文件 | 变化 |
> |---|---|
> | `Ui.java` | 常量从 `16/8/56/14/2/170/150/110` 改为 **`24/12/64/18/5/190/140/105`**；新增 `headerRow()`；`crumb/pageTitle/hint/line/infoRow` 的 padding 全部加大 |
> | `HomeActivity.java` | 62845 → **63864 B**；新增 `P_BLUETOOTH`；`buildAbout()` 从 10 行改为 **8 行** |
> | `RowAdapter.java` | 新增 `Item.header` 分组标题行支持 |
> | `BluetoothPage.java` | **全新文件（18879 B），本次新增**（蓝牙页，21 个页面中的新成员） |
> | `AndroidManifest.xml` | 补上了 `BLUETOOTH` / `BLUETOOTH_ADMIN` 两个权限（**我最初读到时还没有**，见 §4-G1） |
>
> **本报告的基线 = 我最后读到的版本（`Ui.java` 342 行 / `HomeActivity.java` 1695 行 / `AndroidManifest.xml` 51 行 / 含 `BluetoothPage.java`）。**
> 所有结论都基于该版本重新计算过。若在你的代码里行号对不上，请以"引用的常量名/方法名"为准。
> **本报告未做任何修改**（只读审查）：所有"改为 xxx"都只是建议文本，磁盘上的源码仍是你现在的版本。

---

## 0. 审查基准与换算

### 0.1 设备换算（本机事实）

| 项 | 值 | 说明 |
|---|---|---|
| 分辨率 | 1072 × 1448 px | 竖屏，`AndroidManifest.xml:28` 锁 `portrait` |
| density | 300 dpi | `density = 1.875` |
| 换算 | **`px = round(dp × 1.875)`** | dp < 1 会塌成 0 px，所有 dp 值必须 ≥ 1 |
| 逻辑尺寸 | **572 × 772 dp** | 1072/1.875 = 571.7；1448/1.875 = 772.3 |
| **实际可用视口** | **宽 572 dp × 高 ≈ 720 dp** | 772 dp 减去 4.4 系统 status/navigation bar（代码未做沉浸式） |
| 备选机型 | **宽 480 dp**（480×800 屏） | 所有宽度结论都同时给出 480 dp 的结果 |

### 0.2 高度公式与"固定开销"（本报告全部数字的来源）

`LinearLayout` 竖向、无 margin 时总高 = 子 View 高度之和。文字行高按 Android 默认字体度量 **1.2 em**（粗体 1.25 em）计算：

```
crumb  (13sp)：13 × 1.875 × 1.2 = 29.2 px = 15.6 dp ＋ bottomPad 6 dp   = 21.6 dp
title  (22sp粗)：41.3 × 1.25 = 51.6 px = 27.5 dp ＋ bottomPad 14 dp    = 41.5 dp
hint   (13sp)：15.6 dp ＋ topPad 14 dp                                 = 29.6 dp
pagePadding：PAD_Y 12 (top) + 12 (bottom)                              = 24.0 dp
──────────────────────────────────────────────────────────────────────────────────
ListPage 固定开销 = 21.6 + 41.5 + 29.6 + 24.0                          = 116.7 dp
（其中"顶部固定区"面包屑+标题+PAD_Y = 77.1 dp，是每个列表页的硬性成本）
单行占用 = ROW_H 64 ＋ DividerHeight ROW_GAP 5                          = 69 dp/行
```

> **单屏最多能放几行**：`(720 − 116.7) / 69 ≈ 8.7` ⇒ **实测 8 行**（8 行需 718.7 dp，正好贴满）。
> 也就是说：**任何超过 8 个 `RowAdapter` 行的列表页都会溢出**，除非允许滚动。

### 0.3 字号换算的量化陷阱（本次审查最容易被忽略的一条）

`Ui.tv()` 第 57 行 `setTextSize(size)` 是 **sp** 语义（`COMPLEX_UNIT_SP`），不是 px。在 300 dpi 下：

| Ui 常量 | px = sp × 1.875（四舍五入到整 px） | 相邻级差 |
|---|---|---|
| `S_CRUMB = 13` | 24.4 → **24 px** | — |
| `S_HINT = 13` | 24.4 → **24 px** | **0 px（完全相同）** |
| `S_SUB = 15` | 28.1 → **28 px** | +4 px |
| `S_ROW = 18` | 33.8 → **34 px** | +6 px |
| `S_TITLE = 22` | 41.3 → **41 px** | +7 px |

**`Ui.java:19` 声称"字号等级只有四级：面包屑 13 / 标题 22 / 行 18 / 说明 15 / 提示 13"，但这实际是 5 个值、只有 4 个不同尺寸**——`S_CRUMB` 与 `S_HINT` 同为 13sp，在屏幕上 **100% 一样大**。13sp 与 15sp 只差 4 px，在墨水屏上几乎分不出。**建议 `S_CRUMB` 13 → 14**（26 px，与 hint 的 24 px 形成可辨差异）。

---

## 1. 拥挤问题清单

### 1.1 汇总表：v6.1 常量下每个页面所需高度（视口 720 dp）

`Need = 116.7 + n × 64 + (n−1) × 5`

| 页面 | 构建位置（当前行号） | 行数 n | 所需总高 | 720 dp 视口 | 备注 |
|---|---|---|---|---|---|
| 首页 | `HomeActivity.java:339 buildHome()` | 0（按钮网格） | ~340 dp | ✅ 富余 380 dp | 无列表 |
| 书库 | `:470 buildLibrary()` | N（≤300） | 116.7 + N×69 − 5 | ✅ 列表 `weight=1` 自适应 | **单屏 ≈ 8.7 行** |
| 网络传书 | `:715 buildTransfer()` | N（只读展示） | 固定 116.7 + 信息块 3×(56+2) + 二维码 200 + 按钮 70 | ⚠️ **开启服务后列表只剩 ~150 dp（2 行）** | 见 §3.1-D1 |
| 文件 | `:841 buildFiles()` | N | 116.7 + N×69 | ✅ | ≈ 8.7 行 |
| 设置 | `:943 buildSettingsHub()` | 4 | **439.0 dp** | ✅ 富余 281 dp | — |
| 网络 | `:962 buildNetHub()` | **3**（v6.1 新增"蓝牙"行） | **508.0 dp** | ✅ 富余 212 dp | — |
| WiFi | `WifiPage.java:73 build()` | 2 + N | 116.7 + (N+2)×69 | ✅ | ≈ 8.7 槽 |
| **蓝牙** | `BluetoothPage.java:104 build()` | 2 + N + 分组头 | 116.7 + 2×69 + 分组头×(51.7+5) + N×69 | ⚠️ **有 2 个分组头时挤** | 见 §1.7 |
| 阅读设置 | `ReaderSettingsPage.java:54 build()` | 6 | **577.0 dp** | ✅ 富余 143 dp | — |
| 设备设置 | `:1003 buildDeviceHub()` | 4 | **439.0 dp** | ✅ | — |
| 前光 | `LightPage.java:48 build()` | 0 | ~440 dp | ✅ | — |
| 电池 | `:1039 buildBattery()` | 7 | **646.0 dp** | ✅ 富余 74 dp | — |
| 息屏 | `:1074 buildSleep()` | 3 | **370.0 dp** | ✅ | — |
| 时间 | `:1129 buildTime()` | 7 | **646.0 dp** | ✅ | — |
| 系统设置 | `:1022 buildSystemHub()` | 3 | **370.0 dp** | ✅ | — |
| **关于设备** | `:1141 buildAbout()` | **8**（v6.1 已从 10 行压到 8 行） | **719.0 dp** | ⚠️ **只剩 1 dp 余量** | 见 §1.2 |
| 存储 | `:1157 buildStorage()` | 6 | **577.0 dp** | ✅ | — |
| 高级设置 | `:1209 buildAdvanced()` | 5 | **508.0 dp** | ✅ | — |
| 书籍详情弹层 | `:615 showDetail()` | 6 行 + 标题 + 线 + 2 按钮 + 提示 | ~560 dp | ✅ 垂直居中 | 见 §2.2 |
| WiFi 密码页 | `WifiPage.java:483 build()` | 5 键行 + 1 功能键行 | ~590 dp | ⚠️ 高度可以，**宽度溢出** | 见 §1.6 |

**结论**：v6.1 把间距放宽后（`FIXED` 从 92.7 → **116.7 dp**，`ROW_H` 56 → **64**，`ROW_GAP` 2 → **5**），
**单屏可放行数从 ~10.7 行降到 ~8.7 行**，这是一个"用行数换可读性"的取舍，方向正确。
但把 `关于设备` 压到 8 行后**只剩 1 dp 余量**，已经没有任何容错空间。

### 1.2 ★ `关于设备` 现在只剩 1 dp 余量（最高优先级）

`HomeActivity.java:1141-1155` 当前 8 行：**设备型号 / 系统 / 桌面版本 / 硬件 / 序列号 / 屏幕 / 内存 / 存储**

```
Need = 116.7 + 8×64 + 7×5 = 719.0 dp     视口 = 720 dp     余量 = 1 dp
```

1 dp = 1.875 px 的余量意味着**任何一处微调都会把最后一行"内存"顶出屏幕**：
- 把 `S_TITLE` 从 22 改到 24（+2.9 dp）→ **溢出**；
- 把 `PAD_Y` 从 12 改到 14（+4 dp）→ **溢出**；
- 字面量换行/字体度量在真机上比估算高 1%（+7 dp）→ **溢出**。

**而这一页里"内存"恰好是第 8 行**，一旦溢出，被裁掉的就是它。

**改法（三选一，按推荐度排序）**：
1. **删 1 行** ⇒ 8 → 7 行 = 650 dp，**余量 70 dp** ✅ 推荐：
   - `:1152` 的"屏幕"行（`screenSize() + " · 触摸" + ...`）——"屏幕尺寸"在"关于设备"里价值最低，且这页已经标题是"关于设备"；
   - 或 `:1151` 的"序列号"（内容 16 位十六进制，用户基本不会用）。
2. **把这一页的行高单独压到 56 dp**（不推荐，破坏全局一致性）。
3. **接受滚动**（违反"一屏放下"的目标）。

### 1.3 `ROW_GAP`：v6.1 已从 2 → 5，✅ 修好了，但还可以再给一点

`ROW_GAP` 只作 `ListView.setDividerHeight()` 使用（`ListPage.java:81`、`HomeActivity.java:475/729/…`、`WifiPage.java:82`、`BluetoothPage.java:113`、`ReaderSettingsPage.java:63`），且每处都 `setDivider(null)` ⇒ **行与行之间只有纯白空隙、没有任何线条**。

| 版本 | ROW_GAP | px @300dpi | 墨水屏观感 |
|---|---|---|---|
| v6.0 | 2 | **3.75 px** | ❌ 等于没有间隔，配合 `row_normal.xml` 的 `1dp #CCCCCC` 浅灰描边（在墨水屏上几乎不可见）⇒ 所有行糊成一整块 |
| **v6.1** | **5** | **9.4 px** | ✅ 可辨，**这次修改是对的** |
| 建议 | **6** | **11.25 px** | 更好；同时把 `row_normal.xml` 描边 `#CCCCCC` → **`#999999`**（与 `btn_normal.xml` 一致，见 §2.3） |

### 1.4 右侧状态列：v6.1 已 170 → 190 ✅ **这个值选得对**

我把代码里**所有**真实的右状态取值都测了一遍（中文 1.0 em、数字 0.56 em、大写 0.62 em、小写 0.52 em、空格 0.28 em，× 18sp × 1.875）：

| 右状态真实取值 | 出处 | 实测宽 | vs 上限 356 px（190 dp） | vs 旧上限 319 px（170 dp） |
|---|---|---|---|---|
| `确定键（再按一次确认）` | `:1192/1205/1230/1273` | **371 px** | ❌ **仍溢出 15 px（+8 dp）** | ❌ 溢出 52 px |
| `990 MB（可用 412 MB）` | `:1153` | **360 px** | ❌ **仍溢出 4 px** | ❌ 溢出 41 px |
| `0123456789ABCDEF`（序列号） | `:1151` | 315 px | ✅ 余 41 px | ⚠️ 顶格 |
| `屏幕`行 `1072×1448 · 触摸已禁用` | `:1152` | 306 px | ✅ 余 50 px | ✅ 余 13 px |
| `已开启（网络自动）` | `:1136` | 304 px | ✅ 余 52 px | ⚠️ 余 15 px |
| `前光 50% · 电量 87%` | `:958` | 301 px | ✅ 余 55 px | ⚠️ 余 18 px |
| `2026-09-28 星期日` | `:1133` | 297 px | ✅ | ✅ |
| `已连接` / `已开启` / `充电中` | 多处 | 101 px | ✅ 大片空 | ✅ |

**结论**：
- **170 dp 确实是"刚好够、没有余量"**（峰值 315 px / 上限 319 px，只余 4 px）⇒ v6.1 改 190 是对的；
- 但 **190 dp 仍不够前两个字面量**（需要 198 dp 才能装下 `确定键（再按一次确认）`）；
- 而 `190 dp` 的代价是**左标题列少 20 dp**，必须连带把书架的列宽一起调好（v6.1 已调，见 §1.5）。

**所以正确的做法是"190 保持 + 改字面量"**：

| 溢出的字面量 | 出处 | 改为 | 改后宽度 |
|---|---|---|---|
| `确定键（再按一次确认）` | `:1192` `:1205` `:1230` `:1273` | **`再按一次确认`** | 178 px ✅（余 178 px） |
| `990 MB（可用 412 MB）` | `:1153` | **`990 / 412 MB`** | 224 px ✅ |
| `0123456789ABCDEF` | `:1151` | `Ui.ellipsize(serial, 12)` | 235 px ✅ |

### 1.5 书架三列：v6.1 的调整 ✅ **方向对，但幅度不够**

`Ui.bookRow()`（`Ui.java:137-162`）：`书名(weight=1) + 作者(AUTHOR_COL) + 进度(PROGRESS_COL)`

| 版本 | PAD_X | ROW_PAD_X | AUTHOR | PROGRESS | 行可用 | **书名可用** | 18sp 可显示 |
|---|---|---|---|---|---|---|---|
| v6.0 | 16 | 14 | 150 | 110 | 512.0 | **252.0 dp** | **14.0 全角字** |
| **v6.1（现状）** | 24 | 18 | **140** | **105** | 488.0 | **243.0 dp** | **13.5 全角字** ⬇ |
| 480 dp 机（现状） | 24 | 18 | 140 | 105 | 396.0 | **151.0 dp** | **8.4 全角字** ⬇⬇ |

**坏消息：v6.1 虽然把 `AUTHOR_COL` 150→140、`PROGRESS_COL` 110→105（共省 15 dp），但 `PAD_X +8`、`ROW_PAD_X +4`（共吃掉 24 dp），右键状态列又 `+20 dp` ⇒ 书名反而从 252 dp 掉到 243 dp**，480 dp 机上只剩 **8.4 个中文字**。

而 `HomeActivity.java:514` 写的是：
```java
it.title = Ui.ellipsize(titleOf(b), 22);   // 按 22 全角单位准备
```
**代码按 22 字准备，版面只放得下 13.5 字（572dp）/ 8.4 字（480dp）——差 8.5 / 13.6 个字。**
更糟的是 `Ui.row()/bookRow()` 里的 TextView 又设了 `setEllipsize(TruncateAt.END)`（`Ui.java:146/152`），会**再截一次** ⇒ `Ui.ellipsize()` 白算，还可能吐出**两层省略号**。

**作者列 / 进度列是否合理？——现在基本合理，但 `ellipsize` 上限仍需同步：**

| 列 | 现状 | 实测容量 | 判断 |
|---|---|---|---|
| `AUTHOR_COL = 140` | 140 dp / 15sp = **9.3 全角字** | "刘慈欣"=84px、"乔治·R·R·马丁"=191px ✅ | ✅ **合适** |
| `PROGRESS_COL = 105` | 105 dp / 15sp = **7.0 全角字** | 值域只有 `已读完`/`100%`/`12%`/`未读`，真实峰值 **84 px** | ✅ **合适（有 2 倍余量，110→105 改得对）** |
| `authorOf()` 的 `ellipsize(..., 10)` | `HomeActivity.java:550/555` | `"乔治·R·R·马丁"` 中文按 2 计 ⇒ 算出 11 单位 > 10 ⇒ **会被截成 `乔治·R·R·马...`** | ⚠️ **上限应放宽到 12**（140 dp 装得下 9.3 全角字，11 单位 ≈ 6 全角字+3 ASCII，放得下） |

**建议下一步**：
1. `Ui.java:42` `AUTHOR_COL` 140 → **120**（作者名 3~4 字占绝大多数，140 dp 里空着 55 dp）；
2. `Ui.java:43` `PROGRESS_COL` 105 → **100**（值域峰值 84 px = 45 dp，100 dp 有 2 倍余量）；
3. `HomeActivity.java:514` `Ui.ellipsize(titleOf(b), 22)` → **`16`**（与 480 dp 机的实际能力对齐，消除双重截断）；
4. `HomeActivity.java:550/555` `Ui.ellipsize(meta[1], 10)` → **`12`**。

改完后书名可用宽：**572 dp 机 = 268 dp（14.9 字）、480 dp 机 = 176 dp（9.8 字）**。

### 1.6 ★ WiFi 密码页：宽度溢出（v6.1 后依然存在）

| 项 | 现状（`WifiPage.java`） | 572 dp 屏（内容 540 dp） | 480 dp 屏（内容 448 dp） |
|---|---|---|---|
| 字符键 `Ui.key(host, ch, 76, 52)`（`:522`） | 6 列 × 76 = **456 dp** | ✅ 放得下 | ❌ **溢出 8 dp** |
| 功能键（数字模式 4 键）110+110+130+110 = **460 dp**（`:545-575`） | | ✅ | ❌ **溢出 12 dp** |
| 功能键（**字母模式 5 键**）110+110+130+110+110 = **570 dp** | | ❌ **溢出 30 dp** | ❌ **溢出 122 dp** |

**⇒ 现在在字母模式下，功能键行（删除/清空/数字符号/大写/连接）在 572 dp 屏上就已经被裁掉了 —— 这是一个真实的、可复现的排版缺陷。**

**改法**（对应 §4-E）：

| 项 | 现状 | 改为 | 结果 |
|---|---|---|---|
| 字符键尺寸 | `76 × 52` | **`80 × 56`** | 6×80 = 480 dp ✅（540 放得下）；56 dp 与 `ROW_H=64` 呼应，按键也更好按 |
| 功能键尺寸 | `110/130` 混用 | **统一 `88 × 56`** | 4 键 = 352 dp ✅；5 键 = **440 dp** ✅（572 dp 放得下） |
| 480 dp 机兜底 | — | 功能键 **`84 × 56`** | 5 键 = 420 dp ✅（448 放得下） |
| 480 dp 机的字符键 | — | **`72 × 56`** | 6 键 = 432 dp ✅（448 放得下） |

### 1.7 ★ 新增的 `BluetoothPage`：分组头 + 列表的组合会把 720 dp 吃满

`Ui.headerRow()`（`Ui.java:165-174`，v6.1 新增）高度 =
`padding(14 top + 4 bottom) + 15sp 粗体行高(33.6px=17.9dp)` = **约 37.2 dp**，加上行间距 5 dp ⇒ **每个分组头约 42 dp**。

`BluetoothPage.java:322-323` 使用了 `Item.header = true`（"已配对设备 / 附近设备"两个分组）：

```
固定开销 116.7 + 开关/扫描 2×64 + 2 个分组头 2×42 + (N−2)×69
= 116.7 + 128 + 84 + (N−2)×69
```

| 已配对 + 附近 设备总数 N | 所需总高 | 720 dp 视口 |
|---|---|---|
| 2（各 1 台） | 328.7 dp | ✅ |
| 6（各 3 台） | 604.7 dp | ✅ |
| **8**（各 4 台） | **742.7 dp** | ❌ **溢出 23 dp** |
| 10 | 880.7 dp | ❌ 溢出 161 dp |

⇒ **当蓝牙周边设备超过 8 个时这一页必然溢出**（而按键列表只能靠方向键慢慢翻）。
另外 `BluetoothPage.java:128` 的底部提示 **`"方向键选择 · 确定键执行 · 长按确定键取消配对 · 返回键回上一级"` = 61 个全角单位 ≈ 1489 px**，远超单行 1012 px，会折成 2 行（+29.6 dp），把溢出阈值进一步压到 **N ≥ 7**。

**改法**：
1. `BluetoothPage` 的列表只列**已配对**，把"附近设备"做成"确定键扫描"后临时替换列表（避免两段同时常驻）；
2. 或者列表最多显示 **6 行**并在底部提示"共 N 个设备"；
3. 底部提示缩短为 **`方向键选择 · 确定执行 · 长按取消配对`**（= 37 单位 ≈ 903 px ✅ 单行放得下）。

### 1.8 ★ `Ui.hint()` 底部提示普遍超一行宽（新发现，v6.1 后更严重）

`Ui.hint()`（`Ui.java:93-98`）是 **`setSingleLine(true)`**（继承自 `Ui.tv()` `:62`）。所以提示文字**不会折行，会被直接截断**。

**单行可用宽**：572 dp 屏 = 540 dp = **1012 px**；480 dp 屏 = 448 dp = **840 px**。

| 页面 | 提示文字 | 出处 | 实测宽 | 572 dp | 480 dp |
|---|---|---|---|---|---|
| **蓝牙** | `方向键选择 · 确定键执行 · 长按确定键取消配对 · 返回键回上一级` | `BluetoothPage.java:128` | **1489 px** | ❌ 截断 | ❌ 截断 |
| **WiFi** | `方向键选择 · 确定连接 · 长按确定键忘记网络 · 返回键回上一级` | `WifiPage.java:97` | **1448 px** | ❌ 截断 | ❌ 截断 |
| **阅读设置** | `上下选择 · 左右调值 · 确定键换下一档 · 返回键回上一级` | `ReaderSettingsPage.java:78` | **1287 px** | ❌ 截断 | ❌ 截断 |
| WiFi（动态） | `当前：已连接 <SSID> · 确定连接 · 长按确定键忘记网络 · 返回键回上一级` | `WifiPage.java:185` | **945 px**（SSID 短时） | ⚠️ 临界 | ❌ 截断 |
| 前光 | `方向键调整 · 确定保存 · 返回键回上一级` | `LightPage.java:78` | 917 px | ✅ | ❌ 截断 |
| 弹层 | `上下键选择按钮 · 确定键执行 · 返回键关闭` | `HomeActivity.java:660` | 871 px | ✅ | ❌ 截断 |
| 密码页 | `方向键选字符 · 确定输入 · 返回键回上一级` | `WifiPage.java:504` | 838 px | ✅ | ⚠️ 临界 |
| 设置 hub | `方向键选择 · 确定键进入 · 返回键回首页` | `:944` | 780 px | ✅ | ✅ |

`WifiPage.java:185` 的动态提示是**最长可达的那种**：SSID 最多 32 字符（如 `MyHome-Airport-Free-WiFi-5G`），拼接后可达 **1500+ px**。

**⇒ 这是本次审查里**影响面最广**的一条：WiFi / 蓝牙 / 阅读设置三个页面的底部操作提示，现在屏幕上只能看到前半段（"方向键选择 · 确定连接 · 长按确定键忘记网…"），用户看不到"返回键回上一级"。**

**改法**：
1. `Ui.hint()` **改成 `setSingleLine(false)` + `setMaxLines(2)`**（允许折行，2 行最多 +29.6 dp，在 §1.1 的表格里所有页面都还放得下）；
2. 同时把三条过长的提示精简（见 §4-H）。

### 1.9 「推荐值表格」（核心交付物）

#### A. 全局常量（`Ui.java:29-43`）

| 常量 | v6.0 原值 | **v6.1 现状** | 推荐值 | 理由 |
|---|---|---|---|---|
| `S_CRUMB` | 13 | 13 | **14** | 与 `S_HINT` 同为 13 ⇒ 26 px 完全相同，违反自己声明的四级规范 |
| `S_TITLE` | 22 | 22 | **24**（并同步删行/缩标题） | 22sp=41px 与按钮 20sp=38px 只差 3px；**注意：改 24 会让 `关于设备` 8 行溢出（§1.2），必须先删 1 行** |
| `S_ROW` | 18 | 18 | **18（不变）** | 已合适 |
| `S_SUB` | 15 | 15 | **15（不变）** | — |
| `S_HINT` | 13 | 13 | **13（不变）** | 与 `S_CRUMB` 拉开后即成独立层级 |
| `PAD_X` | 16 | **24** | **24（保持）** | ✅ v6.1 这次改对了，与焦点 5 dp 黑框留出呼吸感 |
| `PAD_Y` | 8 | **12** | **12（保持）** | ✅ |
| `ROW_H` | 56 | **64** | **64（保持）** | ✅ 墨水屏可读性明显更好 |
| `ROW_PAD_X` | 14 | **18** | **18（保持）** | ✅ |
| `ROW_GAP` | 2 | **5** | **6** | ✅ 方向对；再 +1 dp 更好 |
| `RIGHT_COL` | 170 | **190** | **190（保持）** | ✅ 实测峰值 315 px，190 dp=356 px 留 41 px 余量（170 只余 4 px）。**但必须同时改 §1.4 那两个字面量** |
| `AUTHOR_COL` | 150 | **140** | **120** | 作者名 3~4 字为主，140 dp 空着 55 dp |
| `PROGRESS_COL` | 110 | **105** | **100** | 值域峰值 84 px=45 dp，105 dp 已有 2 倍余量 |

#### B. 高度预算（用上表推荐值复算，`FIXED = 116.7 dp`）

| 页面 | 行数 | v6.1 现状 | 推荐后 | 720 dp 视口 |
|---|---|---|---|---|
| 设置 / 设备设置 | 4 | 439.0 | 439.0 | ✅ 富余 281 |
| 网络 | 3 | 508.0 | 508.0 | ✅ 富余 212 |
| 阅读设置 / 存储 | 6 | 577.0 | 577.0 | ✅ 富余 143 |
| 电池 / 时间 | 7 | 646.0 | 646.0 | ✅ 富余 74 |
| **关于设备** | 8 | **719.0** | 7 行后 **650.0** | ❌→✅ **必须先删 1 行** |
| 蓝牙（N=8） | 8+2头 | 742.7 | 6 行封顶后 **511.7** | ❌→✅ |
| WiFi 密码页 | 5+1 | ~590 | ~590 | ✅ |

---

## 2. 对齐与一致性

### 2.1 「左标题 + 右状态」是否全页一致？——**列表行一致 ✅，书架行和右列字号不一致 ❌**

| 页面 | 用的控件 | 左 | 右 | 一致？ |
|---|---|---|---|---|
| 设置 / 网络 / 蓝牙 / 阅读设置 / WiFi / 文件 列表 | `Ui.row()` ← `RowAdapter.java:68` / `ListPage.java:81` | weight=1 | `RIGHT_COL=190` 右对齐，**18sp** | ✅ |
| 网络传书信息块（状态/地址/存放位置/提示） | `HomeActivity.detailRow()` `:832` → 内部也是 `Ui.row()` | weight=1 | 190 右对齐 18sp | ✅ |
| 书籍详情弹层（作者/字数/进度/时间/位置） | `HomeActivity.addDetailRow()` `:677` → 内部也是 `Ui.row()` | weight=1 | 190 右对齐 18sp | ✅ |
| **书库（书架）** | `Ui.bookRow()` ← `RowAdapter.java:67` | weight=1 | 作者 140 + 进度 105，**两列都是 15sp（`S_SUB`）** | ❌ **同一"右列"在书库是 15sp，别处是 18sp** |

**建议**：书库的**进度列改 `S_ROW`(18sp)**——它是用户最关心的信息；作者列保持 15sp 作为次要信息，反而形成主次层次。

### 2.2 详情弹层的边距 vs 列表行（题设第 2 条）

| 项 | 列表行 | 详情弹层行（`addDetailRow`, `HomeActivity.java:677-685`） | 一致？ |
|---|---|---|---|
| 行高 | `ROW_H = 64 dp`（`RowAdapter.java:71`） | **44 dp**（`:682`，硬编码） | ❌ **差 20 dp**，同一 `Ui.row()` 在弹层里矮了 1/3 |
| 行左右 padding | `ROW_PAD_X = 18` | 同 18（复用 `Ui.row()`） | ✅ |
| 行间距 | `ROW_GAP = 5`（ListView divider） | **`topMargin = 2`**（`:683`） | ❌ 2 vs 5，且机制不同 |
| 行背景 | `row_bg`（含 5dp 焦点黑框） | `row_normal`（`:680` 强制覆盖，永远无焦点态） | ✅ 故意为之 |
| 行分隔线 | 无 | **无** | ⚠️ 6 行无焦点信息行最需要线条，反而最没有 |
| 外层 padding | `Ui.page()` = 24/12/24/12 | **16/16/16/12 硬编码**（`:622`） | ❌ **左右 16 vs 页面 24，同一屏两套左右边距** |
| 按钮宽高 | — | `MATCH_PARENT × 56 dp`（`:655`，照抄旧的 ROW_H 值） | ❌ 56 vs 64 |

**建议**：
- `:682` 行高 44 → **52**；`:683` margin 2 → **`Ui.ROW_GAP`**；
- `:622` 改为 `panel.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 12))`（弹层内部保持 16 是可以的，**因为弹层的左右外边距是 24**，见 `:670-671`，只要把它写清是"弹层内边距"而不是"页面边距"）；
- `:655` 按钮高 56 → **`Ui.ROW_H`**（跟着常量走）；
- 弹层 6 行之间加 `Ui.line()` 或把 `row_normal` 描边改 `#999999`。

### 2.3 焦点框尺寸不统一（§2.2 的视觉后果）

| 文件 | 描边宽 | 圆角 |
|---|---|---|
| `row_focused.xml:5-6` | **5 dp** | 3 dp |
| `btn_focused.xml:5-6` | **6 dp** | 4 dp |
| `row_normal.xml:4` | 1 dp `#CCCCCC` | 3 dp |
| `btn_normal.xml:4` | 1 dp `#999999` | 4 dp |
| `panel_bg.xml:4` | 4 dp `#000000` | 4 dp |

**两个问题**：
1. **焦点态描边比非焦点态宽 4~5 dp ⇒ 选中/未选中的文字会左右抖动 5 dp = 9.4 px**。在墨水屏上，"按一下方向键文字就横跳一下"是非常刺眼的。**如果保持 5 dp，必须把 `Ui.row()` 的 `ROW_PAD_X` 减 5 做补偿**（即 18 → 13 用于焦点态），或者干脆**把描边宽度统一为 1 dp、只用颜色区分**（`row_focused` = 1dp `#000000`，`row_normal` = 1dp `#999999`）。
2. **同一屏里 5 dp / 6 dp 两种黑框**（详情弹层同时有 6 个 `row_normal` 行 + 2 个 `btn_bg` 按钮）。建议统一。

### 2.4 ★ 硬编码尺寸/字号绕过 Ui 规范的地方（含当前行号）

#### A. ★★ `Ui.java` 自己的 javadoc 与常量**互相矛盾**（v6.1 改了常量没改注释）

`Ui.java:19-24` 的规范注释：

| 注释行 | 注释写的内容 | 实际常量（`:29-43`） | 差 |
|---|---|---|---|
| `:19` | 面包屑 13 / 标题 22 / 行 18 / 说明 15 / 提示 13 | 一致 ✅ | — |
| **`:20`** | **"页面左右 16dp、行高 56dp、行内左右 14dp、行间距 2dp"** | **24 / 64 / 18 / 5** | ❌ **全部过时** |
| `:22` | "按钮统一黑框：`@style/ElderButton` 同款" | `ElderButton` **全项目 0 引用** | ❌ 误导 |
| `:24` | "每个页面固定结构：面包屑 → 页面标题 → 内容 → 底部提示" | 首页不遵守（见 §2.5） | ⚠️ |

**⇒ 这是"规范文件本身失真"的问题：后人读 `Ui.java` 的上半部分会以为间距是 16/56/14/2，按着写新页面就会和现有页面不一致。**

#### B. 字号类硬编码（sp）

| 文件:行（当前） | 代码 | 问题 |
|---|---|---|
| `HomeActivity.java:345` | `cont.setTextSize(22)` | 等于 `S_TITLE`，但它是**按钮**字号；规范里没有"按钮 22"这一级 |
| `HomeActivity.java:433` | `b.setTextSize(20)` | **第 6 个字号等级**（规范只有 4 个不同值）。建议在 `Ui` 里新增 `S_BTN_BIG = 24` / `S_BTN = 18` 并改为引用 |
| `styles.xml:14` | `<item name="android:textSize">34sp</item>`（`ElderButton`） | **第 7 个等级**，且**0 引用**（`R.java` 里存在，`res/` 与 `src/` 全无使用） |
| `TextReaderActivity.java:183` | `titleBar.setTextSize(16)` | 阅读器标题；桌面无此等级 |
| `TextReaderActivity.java:194` | `statusBar.setTextSize(14)` | 与 `S_HINT=13` 不等 |
| `TextReaderActivity.java:225` | `finishedBlurb.setTextSize(16)` | 第 3 处 16sp |
| `TextReaderActivity.java:272` | `tv.setTextSize(20)`（`boxTitle`） | 桌面标题 22sp、阅读器菜单标题 20sp |
| `res/layout/item_book.xml:10` | `android:textSize="24sp"` | ★ **24sp > `S_ROW` 的 18sp**；这是阅读器**所有列表**（菜单/目录/设置/读完页）的行字号 |

#### C. 尺寸类硬编码（dp）

| 文件:行（当前） | 代码 | 问题 |
|---|---|---|
| `res/layout/item_book.xml:5` | `android:layout_height="72dp"` | ★ **72 > `Ui.ROW_H` 的 64**；`Ui.java` 完全管不到阅读器列表 |
| `res/layout/item_book.xml:7-8` | `paddingLeft/Right = 14dp` | 与 `ROW_PAD_X=18` 不一致（且没引用常量） |
| `res/layout/item_book.xml:9/11` | `textColor="#000000"` / `background="@drawable/row_bg"` | 颜色/背景写死 |
| `HomeActivity.java:347` | `Ui.dp(this, 96)` | 首页"继续阅读"按钮高 96，`Ui` 无常量 |
| `HomeActivity.java:348-349` | `topMargin/bottomMargin = Ui.dp(this, 6)` | — |
| `HomeActivity.java:427` | `setMargins(dp(3) × 4)` | 首页 2×2 网格间隙 3 dp，既不是 `ROW_GAP(5)` 也不是任何常量 |
| `HomeActivity.java:622` | `panel.setPadding(dp(16), dp(16), dp(16), dp(12))` | 弹层 padding 与 `PAD_X/PAD_Y` 各写一套（16/16/16/12 vs 24/12/24/12） |
| `HomeActivity.java:655` | `Ui.dp(this, 56)` | 弹层按钮高 = **旧** ROW_H 的值，v6.1 改了 ROW_H 这里没跟着变 |
| `HomeActivity.java:660` | `Ui.dp(this, i == 0 ? 12 : 6)` | — |
| `HomeActivity.java:670-671` | `leftMargin/rightMargin = Ui.dp(this, 24)` | 与 `PAD_X=24` 巧合一致，但没引用常量 |
| `HomeActivity.java:682-683` | `Ui.dp(this, 44)` / `Ui.dp(this, 2)` | 详情行高 44、行距 2（见 §2.2） |
| `HomeActivity.java:726/728` | `Ui.dp(this, 200) × 2` / `topMargin 6` | 二维码边长 200 dp 硬编码 |
| `HomeActivity.java:735-736` | `Ui.dp(this, 64)` / `topMargin 6` | 传输开关按钮 64 dp（**和第 3 套按钮高：96 / 56 / 64**） |
| `HomeActivity.java:377-381` | 首页按钮 `setId(1001..1005)` | 与 `res/values/ids.xml` 的 `btn_*` 是**两套 id 体系**（ids.xml 是 v5 残留，代码全用 1001-1005） |
| `WifiPage.java:491` | `box.setPadding(dp(14), dp(10), dp(14), dp(10))` | 密码框 padding 14/10（`ROW_PAD_X` 已改 18，这里没跟） |
| `WifiPage.java:522/588` | `Ui.key(..., 76, 52)` / `actionKey(..., 110/130)` | 键盘尺寸硬编码（见 §1.6） |
| `WifiPage.java:545-575` | `110 / 110 / 130 / 110 / 110` | 5 个功能键宽度散在 5 处 |
| `LightPage.java:55-57` | `dp(72)` / `topMargin dp(24)` / `bottomMargin dp(16)` | 滑条高与上下留白硬编码 |
| `LightPage.java:72` | `nlp.topMargin = Ui.dp(host, 12)` | — |
| `TextReaderActivity.java:184/195/226/273` | 4 套不同上下 padding：`(padX,8,padX,4)` / `(padX,4,padX,8)` / `(padX,6,padX,12)` / `(padX,12,padX,6)` | 且 `padX` 来自 `cfg.marginX`（用户可调到 **0**）⇒ 文字贴屏边 |

#### D. 死代码 / 残留（会误导后续维护）

| 文件 | 内容 | 状态 |
|---|---|---|
| `Ui.java:22` | 注释里的 `@style/ElderButton` | 0 引用，且 34sp 与规范冲突 |
| `Ui.java:235-241` | `static String bar(int, int)` | **0 引用**（死代码），且方法体首行缩进错乱 |
| `res/values/ids.xml` | 7 个 id | 仅 `R.java` 存在，代码未引用（`HomeActivity.java:377-381` 用 1001-1005） |
| `res/values/strings.xml:4-14` | `entry_*` / `loading` / `share_*` / `back` | 桌面全部用中文字面量，`strings.xml` 是 v5 残留 |
| `WifiPage.java:35` | `private final LinearLayout root = null;` | 声明即 null，从未使用 |
| `BluetoothPage.java:38-40` | `PROFILE_HEADSET/A2DP/INPUT` | 需确认是否真的用于 `connect/disconnect`（本次未逐行核对到使用点） |
| `res/layout/item_book.xml` | 整个布局 | 名字叫 "book"，实际只被 `TextReaderActivity.java:308` 当**菜单项**用 |
| `Ui.java:235` | `bar()` 旁边的缩进 | `static String bar(...) {        int filled = ...` 一行里挤了两个语句 |

### 2.5 ★ 首页的内部顺序与全站相反（题设第 2 条）

规范（`Ui.java:24`）写的是「**面包屑 → 页面标题 → 内容 → 底部提示**」，**其余 20 个页面全部遵守**（`ListPage.java:74-75`、`WifiPage.java:75-76`、`BluetoothPage.java:106-107`、`LightPage.java:50-51`、`ReaderSettingsPage.java:56-57`，以及 `HomeActivity` 的所有 `buildXxx`）。

**唯独首页反了**（`HomeActivity.java:340-341`）：

```java
339  private Page buildHome() {
340      page.addView(Ui.pageTitle(this, "JDRead OS"));   // ← 标题先
341      page.addView(Ui.crumb(this, "电子纸阅读系统 · 返回键=上一级"));  // ← 面包屑后
```

而且它的 `crumb` 位置塞的是**副标题文案**（"电子纸阅读系统 · 返回键=上一级"），不是"< 上级"式的面包屑。⇒ **首页顶部占 3 行（大标题 + 副标题 + 续读按钮），其余页面顶部占 2 行（面包屑 + 标题）**，进首页时视觉锚点会跳一下。

**建议**：`HomeActivity.java:340-341` 两行**对调**，并把 `:341` 的文案改为 `"< 主屏 · 返回键=上一级"`。

### 2.6 ★ 阅读器与桌面是两套完全不同的行样式（跨 Activity 不一致）

| 项 | 桌面（`Ui.row` / `RowAdapter`） | 阅读器（`item_book.xml` + `TextAdapter`） |
|---|---|---|
| 行高 | **64 dp**（v6.1） | **72 dp**（`item_book.xml:5`） |
| 字号 | **18 sp**（`S_ROW`） | **24 sp**（`item_book.xml:10`） |
| 左右 padding | 18 dp | 14 dp（值不同、来源不同） |
| 行间距 | `ROW_GAP = 5`（dividerHeight） | **0**（`TextReaderActivity.java:283` `setDividerHeight(0)`） |
| 焦点框 | `row_bg` → 5dp 黑框 | 同为 `row_bg` ✅ |
| 单屏行数（720 dp） | **≈ 8.7 行** | **≈ 9 行**（720/80） |

**⇒ 用户从桌面（18sp / 64dp / 5dp 间距）进入阅读器菜单（24sp / 72dp / 0 间距），字号突然大 33%、行距变成 0。这是"硬编码绕过 Ui 规范"的最典型证据：`item_book.xml` 整个文件都在规范之外。**

顺带：`TextReaderActivity.java:497` 的菜单项 **"阅读设置（字号 · 行距 · 边距 · 方向）" = 21 个全角字**，在 24sp 单行下 480 dp 屏（可用 448 dp ⇒ 只能显 19 字）**必被截断**。

---

## 3. 可用性 / 缺陷

### 3.1 ★ 「按了没反应」的状态（题设明确问到）

| # | 位置（当前行号） | 现象 | 根因 |
|---|---|---|---|
| **D1** | `HomeActivity.java:732`（网络传书列表） | 列表能拿到焦点、上下键能高亮，**但按确定键完全无反应** | `final ListView list = new ListView(this);` —— 用的是**系统 `ListView` 而不是 `Ui.KeyListView`**，并且**从未 `setOnItemClickListener`**。`list.setFocusableInTouchMode(true)`（`:731`）让它能抢焦点 ⇒ 变成一个"能高亮但点不动的假列表"。**至今未修。** |
| **D2** | `HomeActivity.java:849-929`（文件页空目录） | 目录为空时按确定键**无任何反馈** | `entries` 为空 ⇒ `onPick` 里 `position >= entries.size()` 直接 `return`，既没 toast 也没底部提示 |
| **D3** | `HomeActivity.java:886-895`（打开 epub/pdf/mobi） | 可能**静默无反应** | `RootCmd.openBook()` 返回 false 时走 `toast(...)`，而 **`toast` 是系统 Toast**：全屏重绘 + 2 秒消失。作者自己在 `WifiPage.java:194` 写了"不用系统 Toast，信息直接写在底部提示行（墨水屏更省刷新）"⇒ **自相矛盾** |
| **D4** | `HomeActivity.java:1278-1288` `confirm()` | **跨页面"待确认"状态不清除** | `armedKey` 只在 `confirm()` 内维护，切页/返回都不重置。在"存储"页 arm 了 `"clearRecords"` 后 5 秒内返回、再到"高级设置"按同一位置的行（arm `"clearAll"`）⇒ 行为侥幸正确但语义已错位；**一旦将来两页复用同一个 key，就会一次按键直接清空数据** |
| **D5** | `WifiPage.java:138-192` + `:120-136` | **每 2 秒 `notifyDataSetChanged()` 重建全部行** | `refresh()` → `adapter.setItems(rows)`，而 `RowAdapter.getView`（`:58`）每次都 `new` 一个行 ⇒ 墨水屏上用户按方向键选择的瞬间，2 秒后列表重建、**选中高亮闪动、焦点可能跳回**。违反"墨水屏不要持续重绘" |
| **D6** | `BluetoothPage.java:146-167` | 同 D5，但**间隔 2.5s / 3s** | 加上蓝牙扫描本身就耗电，墨水屏上还会持续重绘 |

**D3 补充**：`WifiPage.java:186-191` 那套「页内 flash 提示 5 秒」的做法是对的，`BluetoothPage.java:400-405` 也照做了 ✅ —— 建议把 `HomeActivity.toast()` 的关键路径也改成同样的页内提示。

### 3.2 ★ 长文本与超长值截断

| # | 位置（当前行号） | 问题 |
|---|---|---|
| **E1** | `HomeActivity.java:514` vs `Ui.java:137-162` | `Ui.ellipsize(titleOf(b), 22)` 与版面实际可显（**243 dp = 13.5 字** @572dp / **151 dp = 8.4 字** @480dp）**差 8.5 / 13.6 字** ⇒ 永远看不到 `Ui.ellipsize` 保留的部分，还可能**双重省略号**（TextView 自己又 `setEllipsize` 一次） |
| **E2** | `HomeActivity.java:550/555` | `authorOf()` 用 `Ui.ellipsize(..., 10)`，但作者列 140 dp = 9.3 全角字；`"乔治·R·R·马丁"` 算出 11 单位 ⇒ **被截成 `乔治·R·R·马...`**。建议 `10 → 12` |
| **E3** | `HomeActivity.java:780` | 传输页文件名 `Ui.ellipsize(..., 30)`，那一行左列只有 **298 dp = 16.6 全角字**（480dp 机 206 dp = 11.4 字）⇒ 30 严重偏高。建议 **18** |
| **E4** | `HomeActivity.java:867/869` | 文件页 `"[ " + ellipsize(name, 26) + " ]"`（26 单位 + 4 个 ASCII）⇒ 需要约 30 单位，超左列。建议 **22** |
| **E5** | `HomeActivity.java:637` | 详情弹层"文件位置" `ellipsize(b.fileName(), 24)`：弹层行可用 = 572 − 2×24(弹层外) − 2×16(弹层内) − 2×18(rowPad) − 190(RIGHT_COL) = **约 272 dp ⇒ 15 全角字**。建议 **16** |
| **E6** | `HomeActivity.java:1153` | `"990 MB（可用 412 MB）"` = **360 px > 190 dp 的 356 px** ⇒ **仍溢出**。改 **`"990 / 412 MB"`**（224 px） |
| **E7** | `HomeActivity.java:1192/1205/1230/1273` | `"确定键（再按一次确认）"` = **371 px > 356 px** ⇒ **仍溢出**。改 **`"再按一次确认"`**（178 px） |
| **E8** | `HomeActivity.java:1151` | 序列号 16 位十六进制 = 315 px（余 41 px）⚠️ 机型不同可能更长。建议 `Ui.ellipsize(serial, 12)` |
| **E9** | `HomeActivity.java:1150` | v6.1 把"硬件"合并为 `cpu + " · 内核 " + kernel`；`kernel = System.getProperty("os.version")` 可达 20~50 字符 ⇒ **与 CPU 名拼在一起后必然超 190 dp**。建议只取主版本（正则 `^\d+\.\d+\.\d+`） |
| **E10** | `HomeActivity.java:1152` | `screenSize() + " · 触摸" + ("已禁用"/"可用")` ⇒ "1072×1448 · 触摸已禁用" = **306 px**（余 50 px）✅ 但这个合并后的行已经很长，再改字就要溢出 |
| **E11** | `HomeActivity.java:1136` | `"已开启（网络自动）"` = 304 px（余 52 px）✅，但建议改 **`"网络自动"`**（111 px）留出余量 |
| **E12** | `TextReaderActivity.java:497` | 菜单项 "阅读设置（字号 · 行距 · 边距 · 方向）" = 21 全角字，480 dp 屏（448 dp / 24sp = 19 字）**必截断**。建议改 **"阅读设置（字号/行距/边距）"** |
| **E13** | `WifiPage.java:486` | 密码页标题 `"连接 " + ellipsize(ssid, 26)`：SSID 最长 32 字节，26 单位在 480 dp 屏（22 全角字）会再截一次。建议 **22** |

### 3.3 空态（题设明确问到）

| 场景 | 当前处理 | 出处 | 评价 |
|---|---|---|---|
| **书库为空** | `hint.setText("书库为空 · 用「网络传书」把 txt/epub 传进来")` | `HomeActivity.java:522-524` | ✅ **做得对**（给了明确下一步）。但列表区 `weight=1` 仍占满屏 ⇒ 呈现为**一整片白**，提示在最底部容易被忽略。建议空态时 `libList.setVisibility(GONE)`，把提示移到页面中部并用 `S_TITLE` |
| **没扫到 WiFi** | `RowAdapter.Item.of("（正在扫描…）", "")` | `WifiPage.java:172-175` | ⚠️ **永远是"正在扫描…"**——`refresh()` 每 2 秒重跑，`nets` 为空就写这句，**没有"扫描完成但没找到"的区分**。建议加计时：扫描开始 8 秒后仍为空 ⇒ 改 **"没有搜到网络 · 确定键重新扫描"** |
| **WiFi 关闭** | `"WiFi 已关闭" / "确定键打开"` | `WifiPage.java:176-178` | ✅ |
| **蓝牙无模块** | `"无模块"` | `HomeActivity.java:985 bluetoothShort()` | ⚠️ 只显示"无模块"，没有说明"本机没有蓝牙硬件"。建议在蓝牙页顶部给一行说明 |
| **蓝牙未配对设备** | 见 `BluetoothPage.java:322-323` 的分组头机制 | — | 需确认空分组是否仍画分组头（若画，会出现"已配对设备"下面什么都没有的悬空标题） |
| **文件页空目录** | ❌ **完全无提示** | `HomeActivity.java:849-929` | 见 D2。建议 `entries.isEmpty()` 时 `hint.setText("这个文件夹是空的 · 返回键回上一级")` |
| **传输页 Books 为空** | ❌ 列表是白的，只有状态/地址行 | `HomeActivity.java:782-784` | 建议补"还没有传过书 · 手机扫码上传" |
| **目录（TOC）为空** | `toastText("正在解析目录，请稍等…")` | `HomeActivity.java:551` | ✅ |
| **不存在的页面 id** | `create()` 返回 null ⇒ `open()` 里 `if (p == null) return;` | `HomeActivity.java:251-257` | ⚠️ **静默失败**：如果 `P_BLUETOOTH` 这类分支拼错，用户按确定键后**完全没反应**。建议加 `toast("页面不存在：" + id)` |

### 3.4 焦点落点（题设明确问到）

| 页面 | 焦点处理 | 落点 | 评价 |
|---|---|---|---|
| 首页 | `cont.requestFocus()`（`:413`） | 「继续阅读」 | ✅ 可预期（注释也写了"走位可预期"） |
| 书库 | `if (getSelectedItemPosition() < 0) setSelection(0); requestFocus()`（`:520-525`） | 第 1 行 | ✅ |
| 文件 | `list.setSelection(0); requestFocus()`（`:918-921`） | 第 1 行 | ⚠️ **每次 `onShow` 强制回第 1 行**，从子目录返回也会被重置 ⇒ 失去位置记忆 |
| 设置/网络/设备/系统（`ListPage`） | `apply(); setSelection(keepRow); requestFocus()` | **上次位置** | ✅ 返回上级保留位置 |
| 阅读设置 | `if (getSelectedItemPosition() < 0) setSelection(0)` | 上次位置 | ✅ |
| WiFi / 蓝牙 | 同阅读设置 | 上次位置 | ✅ |
| 前光 | `slider.requestFocus()`（`LightPage.java:100`） | 滑动条 | ✅ |
| 网络传书 | `toggle.requestFocus()`（`:821`） | 「开启传输服务」 | ⚠️ 但上下键会从按钮走进那个"假列表"（D1） |
| **书籍详情弹层** | `detailActionA.requestFocus()`（**`:674`**） | 「继续阅读」 | ⚠️ **是在 `showDetail()` 里同步调用，此时 `wrap` 还没 attach 到 window**（`overlayLayer.addView(wrap, wlp)` 在其后）。对未 attach 的 View 调 `requestFocus()` 在 4.4 上**多数无效** ⇒ 弹层可能"没有焦点框、按确定键也没反应" |
| **WiFi 密码页** | `render()` 末尾对第一排第一个键 `requestFocus()`（`WifiPage.java:579-584`） | 第 1 个字符键 | ⚠️ 同样问题：`render()` 里刚 `removeAllViews()` + `addView`，新键还没 attach |
| **`Page` 空壳方法** | — | — | **22 处 `return false;`**（`HomeActivity` 14 / `WifiPage` 4 / `ListPage` 2 / `LightPage` 2 / `ReaderSettingsPage` 2 处左右）。其中 **5 个 Page 的两个键方法全是空壳**：`buildHome`(`:415`/`:418`)、`buildLibrary`(`:530`/`:533`)、`buildTransfer`(`:823`/`:826`)、`buildFiles`(`:923`/`:926`)、`WifiPwdPage`(`WifiPage.java:626`/`:630`) ⇒ 这些页面**完全依赖系统焦点导航**，一旦焦点落到"非控件"（如 D1 的假列表）就再没有恢复手段 |

**修法**：`HomeActivity.java:674` 与 `WifiPage.java:582` 都改成 `post()`：
```java
detailActionA.post(new Runnable() { public void run() { detailActionA.requestFocus(); } });
```

### 3.5 返回路径一致性

| 页面 | 面包屑文案 | 行为 | 一致？ |
|---|---|---|---|
| 首页 | （无面包屑，见 §2.5） | 返回键 → `stack` 空 → **什么都不做、也没有提示**（`:274-276`） | ⚠️ 用户会以为按键坏了。建议加页内提示"已到主屏" |
| 书库 | `< 首页` | ✅ 回首页 | ✅ |
| 网络传书 | `< 上一级` | 从"网络"进 ⇒ 回"网络" | ⚠️ **文案是"上一级"不是具体页名**，与书库的"< 首页"不统一 |
| 文件 | `< 首页` / `< 上一级`（动态） | ✅ 回上一层目录 | ✅ 做得好 |
| 设置 hub | `< 首页`（`:944`） | ✅ | ✅ |
| 网络 | `< 设置`（`:963`） | ✅ | ✅ |
| WiFi | `< 设置 / 网络` | ✅ 回"网络" | ✅ |
| **蓝牙** | `< 设置 / 网络`（`BluetoothPage.java:106`） | ✅ 回"网络" | ✅ |
| WiFi 密码页 | `< 设置 / 网络 / WiFi` | ✅ 回 WiFi | ✅ |
| **阅读设置** | `< 设置 / 阅读设置`（`:57`） | 回"设置"，但文案**重复了本页页名** | ❌ 应为 `< 设置`（其他三级页都是"< 上级路径"格式） |
| 设备设置 | `< 设置`（`:1004`） | ✅ | ✅ |
| 前光 / 电池 / 息屏 / 时间 | `< 设置 / 设备设置` | ✅ | ✅ |
| 系统设置 | `< 设置`（`:1023`） | ✅ | ✅ |
| 关于设备 / 存储 / 高级设置 | `< 设置 / 系统设置` | ✅ | ✅ |
| 详情弹层 | — | ✅ 返回键关闭（`onDetailKey` `:696-699`） | ✅ |
| 阅读器 | — | 方案甲：阅读→菜单→书架；目录/设置→菜单 | ⚠️ 与桌面"逐级返回"是**两套模型**（桌面上任何页 1 次返回键就够，阅读器里"返回书架"要 2 次） |

**总评：返回路径的主干（页面栈 + 只认返回键 + 页面上不放返回按钮）设计正确且 21 个页面全一致 ✅**，剩下的只是文案格式（"上一级" vs 具体页名）和个别页的体验问题。

### 3.6 其他缺陷

| # | 位置 | 问题 |
|---|---|---|
| **G1** | `HomeActivity.java:307-320` / `Ui.java:311-330` | `onKeyDown` **没有处理上下键的长按加速**（上下键直接 `super`）⇒ 300 本书要按 300 次。建议在 `KeyListView` 里对 `event.getRepeatCount() >= 5` 做步进跳 3 行 |
| **G2** | `HomeActivity.java:695-711` `onDetailKey()` | 弹层里**上下键和左右键行为相同**（都是 `detailFocus = 1 - detailFocus`）；且**兜底 `return true` 吞掉所有其他键**（`:710`） |
| **G3** | `HomeActivity.java:1292-1299` `clickTooFast()` | 只防**按钮**的 500ms 重复触发；`Ui.KeyListView` 的确定键**没有防抖** ⇒ 长按确定键会先触发 `onPick`（`repeatCount==0`）再在 `repeatCount>=3` 触发 `onHold` |
| **G4** | `ReaderSettingsPage.java:66-74` | `onPick → adjust(+1)`、`onHold → adjust(-1)` **叠加 G3** ⇒ **长按确定键会先 +1 再 −1，净效果变成"按了没反应"**。这正是题设问的"按了没反应"的一种。建议**去掉长按反向**，长按等同短按 |
| **G5** | `ListPage.java:91-96` | `onHold` 也调 `action.run(..., 0)`（与 `onPick` 完全相同）⇒ **长按和短按无区别**，白做长按检测还引入 G3 的双触发 |
| **G6** | `Ui.java:105` | `Math.max(1, dp(c, 1) / 2)`：`dp(1) = round(1.875) = 2 px`，`2/2 = 1 px` ✅ 侥幸得到 1 px。但 **0.5 dp 的线在 300 dpi 上是 1 px，会因抗锯齿发灰**，建议直接 `dp(c, 1)`（2 px 实线，更黑） |
| **G7** | `Ui.java:278-286` `Slider.onDraw` | `stroke = max(2, h/12)`，滑条高 72 dp = 135 px ⇒ `stroke = 11 px`；`inner = stroke*2 = 22 px` ⇒ 填充块上下各空 22 px，**满 100% 时右侧仍留白，视觉上"到不了头"**。建议 `stroke = max(2, h/16)`、`inner = stroke + 2` |
| **G8** | `HomeActivity.java:1278-1288` + `:1189-1197` | "清空阅读记录"依赖 5 秒内第二次确认，但**这 5 秒里没有任何可见倒计时**，提示还是 2 秒即消失的 Toast ⇒ 用户 3 秒后按第二次时屏幕上已无提示 |
| **G9** | `WifiPage.java:166` + `:314-349` | `onPickRow` 的 `int idx = position - 2` 依赖"前两行固定是开关+重新扫描"的隐式约定。**蓝牙页也有同样的模式**（`BluetoothPage.java:317` 附近）⇒ 建议提取 `FIRST_NET` 常量 |
| **G10** | `WifiPage.java:176-179` | WiFi 关闭时只加 1 行，`position==2` 会走到 `idx=0 >= nets.size()`（空）分支打开 WiFi ✅ 逻辑侥幸正确，但**依赖空 nets 的巧合** |
| **G11** | `BluetoothPage.java:26-34` 注释 | 作者已注明"HID 键盘配对时 4.4 会弹系统配对码窗口，无法避免"—— ⚠️ **这与项目里"绝不调用系统界面/弹窗"的原则冲突**，建议在 README 里显式登记为已知例外（代码注释已经写了，✅ 但用户可见性不足） |
| **G12** | `AndroidManifest.xml:13-14` | ~~未申请 BLUETOOTH 权限~~ → **审查进行中已被补上**（我最初读到 `:9-15` 时只有 7 个权限、没有 BLUETOOTH；复查时 `:13 BLUETOOTH` / `:14 BLUETOOTH_ADMIN` 已出现）。`BluetoothPage.java` 用到 `enable/disable/startDiscovery/cancelDiscovery/getBondedDevices/getProfileProxy/getRemoteDevice` ⇒ 这两个权限**都是必需的**，现已齐全 ✅。**唯一仍需注意**：Android 4.4 上 `BluetoothAdapter.enable()` 属隐藏 API，普通应用调用会被静默拒绝（返回 false 而不抛异常）⇒ 代码里的 `boolean ok = adapter.enable();` 需检查 `ok == false` 时的提示文案（见 §3.6-G13） |
| **G13** | `BluetoothPage.java`（`enable/disable` 调用点） | `boolean ok = adapter.enable();` / `adapter.disable();` 在 4.4 上**非系统应用通常返回 false** | 必须处理 `ok == false`：底部提示 **"系统拒绝开启蓝牙 · 请到系统设置开启"**，否则这一行就是"按了没反应" |

---

## 4. 可执行修改建议（文件 + 行号 + 具体数值）

### A. 全局规范 `src/com/jdread/elderhome/Ui.java`

| # | 位置 | 现状 | 改为 |
|---|---|---|---|
| A1 | `:20` | 注释 `页面左右 16dp、行高 56dp、行内左右 14dp、行间距 2dp` | **`页面左右 24dp、行高 64dp、行内左右 18dp、行间距 5dp`** ★ 注释与常量必须一致 |
| A2 | `:22` | 注释 `按钮统一黑框：@style/ElderButton 同款` | `按钮统一黑框：@drawable/btn_bg（白底黑字，焦点 6dp 黑框）`（`ElderButton` 0 引用） |
| A3 | `:24` | 注释 `每个页面固定结构：面包屑 → 页面标题 → 内容 → 底部提示` | 保留 ✅，但首页需按 A-§B1 修正 |
| A4 | `:29` | `S_CRUMB = 13` | **`14`**（与 `S_HINT` 拉开，13sp 与 13sp 26 px 完全相同） |
| A5 | `:30` | `S_TITLE = 22` | **`24`**（**必须先执行 §B7 的"关于设备删 1 行"**，否则溢出） |
| A6 | `:40` | `ROW_GAP = 5` | **`6`**（9.4 px → 11.25 px） |
| A7 | `:42` | `AUTHOR_COL = 140` | **`120`**（省 20 dp 给书名） |
| A8 | `:43` | `PROGRESS_COL = 105` | **`100`** |
| A9 | `:31` 之后 | （无按钮字号常量） | 新增 `static final int S_BTN_BIG = 24;` 与 `static final int S_BTN = 18;` |
| A10 | `:93-98` | `hint()` 继承 `setSingleLine(true)` ⇒ 超长提示被**截断**（§1.8） | 加 `t.setSingleLine(false); t.setMaxLines(2);` |
| A11 | `:105` | `Math.max(1, dp(c, 1) / 2)` | `dp(c, 1)`（2 px 实线，墨水屏更黑） |
| A12 | `:235-241` | `static String bar(...)` 死代码 + 缩进错乱 | **删除**（0 引用） |
| A13 | `:278-285` | `stroke = max(2, h/12)` / `inner = stroke*2` | `stroke = max(2, h/16)` / `inner = stroke + 2` |
| A14 | `:311-330` | 上下键直接 `super` | 增加长按步进：`if ((keyCode == DPAD_UP \|\| keyCode == DPAD_DOWN) && event.getRepeatCount() >= 5) { setSelection(clamp(pos ± 3)); return true; }` |
| A15 | `:118/142/169` | `ROW_PAD_X` 用于行内 padding | 若采用 §2.3 的"焦点框 1dp"方案则不用改；**若保持 5dp 焦点框，需为焦点态补偿 −5 dp** |

### B. 页面级 `src/com/jdread/elderhome/HomeActivity.java`

| # | 位置 | 现状 | 改为 |
|---|---|---|---|
| B1 | `:340-341` | 首页 `pageTitle` 在 `crumb` **之前** | **两行对调**（面包屑 → 标题），并把 `:341` 文案改为 `"< 主屏 · 返回键=上一级"` |
| B2 | `:345` | `cont.setTextSize(22);` | `cont.setTextSize(Ui.S_BTN_BIG);` |
| B3 | `:433` | `b.setTextSize(20);` | `b.setTextSize(Ui.S_BTN);` |
| B4 | `:732-747`（**网络传书假列表 = D1**） | `new ListView(this)` + 无 `setOnItemClickListener` | 二选一：① 改 `Ui.KeyListView` 并在 `setClick` 里实现"确定打开该文件"；② **推荐**：改成 `Ui.vbox()` + 逐行 `detailRow()`，**不设 focusable**，让焦点只留在"开启传输服务"按钮上；同时 `:739-740` 的 `weight=1` 改成固定高度（如 `Ui.dp(this, 4 * 66)`），把空间还给二维码 |
| B5 | `:780` | `Ui.ellipsize(fs[i].getName(), 30)` | **`18`** |
| B6 | `:514` | `Ui.ellipsize(titleOf(b), 22)` | **`16`** |
| B7 | `:550/555` | `Ui.ellipsize(..., 10)`（作者） | **`12`** |
| B8 | **`:1141-1155`（关于设备 8 行 → 7 行）** | 8 行 = 719.0 dp（**余 1 dp**） | **删 1 行**：删 `:1152` 的"屏幕"行（或 `:1151` 的"序列号"）⇒ 7 行 = 650.0 dp，**余 70 dp** |
| B9 | `:1150` | `cpu + " · 内核 " + kernel` | 内核只取主版本：`kernel.replaceAll("(^\\d+\\.\\d+\\.\\d+).*", "$1")` |
| B10 | `:1151` | `serial`（16 位） | `Ui.ellipsize(serial, 12)` |
| B11 | `:1136` | `"已启用（网络自动）"` | **`"网络自动"`**（111 px） |
| B12 | `:1153` | `mem[0] + " MB（可用 " + mem[1] + " MB）"` | **`mem[0] + " / " + mem[1] + " MB"`**（224 px） |
| B13 | `:1192` `:1205` `:1230` `:1273` | `"确定键（再按一次确认）"` | **`"再按一次确认"`**（178 px） |
| B14 | `:637` | `Ui.ellipsize(b.fileName(), 24)` | **`16`** |
| B15 | `:682` | `Ui.dp(this, 44)`（详情行高） | **`Ui.dp(this, 52)`** |
| B16 | `:683` | `lp.topMargin = Ui.dp(this, 2)` | **`Ui.dp(this, Ui.ROW_GAP)`** |
| B17 | `:655` | `Ui.dp(this, 56)`（弹层按钮高） | **`Ui.dp(this, Ui.ROW_H)`** |
| B18 | `:622` | `panel.setPadding(dp(16), dp(16), dp(16), dp(12))` | 改为引用常量：`panel.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 12))`（**注意这里 16 是"弹层内边距"，与 `PAD_X=24` 是两回事，建议提为 `Ui.PANEL_PAD = 16` 常量**） |
| B19 | `:670-671` | `leftMargin/rightMargin = Ui.dp(this, 24)` | `Ui.dp(this, Ui.PAD_X)` |
| B20 | **`:674`** | `detailActionA.requestFocus();` | **`detailActionA.post(new Runnable() { public void run() { detailActionA.requestFocus(); } });`** ★ 修"弹层没有焦点、按了没反应" |
| B21 | `:660` | `Ui.dp(this, i == 0 ? 12 : 6)` | `Ui.dp(this, i == 0 ? 12 : Ui.ROW_GAP)` |
| B22 | `:427` | `setMargins(dp(3) × 4)` | `Ui.dp(this, Ui.ROW_GAP)`（与全站行距一致） |
| B23 | `:347-349` | 首页续读按钮 `96 dp` / margin `6` | 提为常量 `HOME_MAIN_BTN_H = 96` / `BTN_GAP = 6`；或统一到 `Ui.ROW_H * 1.5 = 96` |
| B24 | `:735-736` | 传输开关按钮 `64 dp` / margin `6` | `Ui.dp(this, Ui.ROW_H)` / `Ui.dp(this, Ui.ROW_GAP)` |
| B25 | `:918-921`（文件页） | `list.setSelection(0)` 每次 onShow 都重置 | 加 `private int lastSel = 0;`，`onShow` 里 `setSelection(lastSel)`，`onPick` 里更新 |
| B26 | `:849-929`（文件页空目录） | 按确定键无反馈（D2） | `if (entries.isEmpty()) hint.setText("这个文件夹是空的 · 返回键回上一级");` |
| B27 | `:887-893` | 打开 epub/pdf/mobi 失败时的提示 | 与 `:354` 的"书库为空"提示一样改走**页内提示行**而不是 Toast |
| B28 | `:292-301 show()` | `armedKey` 跨页不清（D4） | 在 `show()` 开头加 `armedKey = "";` |
| B29 | `:1278-1288` | `confirm()` 用 Toast 提示 | 改走页内提示行（`ListPage.setHint()` 已存在，`:67-70`），并在提示里带剩余秒数 |
| B30 | `:251-257 open()` | `p == null` 静默返回 | `toast("页面不存在：" + id)` |
| B31 | `:867/869` | `"[ " + ellipsize(name, 26) + " ]"` / `ellipsize(name, 26)` | **`22`** |
| B32 | `:377-381` | 首页按钮 `setId(1001..1005)` | 与 `res/values/ids.xml` 二选一（建议改用 `R.id.btn_*`，或删掉 ids.xml） |

### C. `src/com/jdread/elderhome/ListPage.java`

| # | 位置 | 现状 | 改为 |
|---|---|---|---|
| C1 | `:91-96` | `onHold` 与 `onPick` 完全相同（G5） | `onHold` 改为**只更新底部提示**（或删除长按语义），避免与 `onPick` 叠加 |
| C2 | `:100-102` | 底部 hint `WRAP_CONTENT` 紧贴列表末行 | 给 hint 加 `topMargin = Ui.dp(host, 8)` |
| C3 | `:67-70` | `setHint(String)` 已有 ✅ | 保留，并让 `HomeActivity.confirm()` 复用它（B29） |

### D. `src/com/jdread/elderhome/ReaderSettingsPage.java`

| # | 位置 | 现状 | 改为 |
|---|---|---|---|
| D1 | `:67-73` | `onPick → adjust(+1)`、`onHold → adjust(-1)`（G4） | **删掉 `onHold` 里的 `adjust(-1)`**，与 `onPick` 一致 |
| D2 | `:78` | 提示 53 单位 = 1287 px（**超行宽被截断**，§1.8） | 缩短为 **`上下选择 · 左右调值 · 确定换档`**（= 23 单位 ≈ 560 px ✅） |
| D3 | `:57` | `"< 设置 / 阅读设置"` | **`"< 设置"`**（与其他三级页"< 上级路径"格式统一） |

### E. `src/com/jdread/elderhome/WifiPage.java`

| # | 位置 | 现状 | 改为 |
|---|---|---|---|
| E1 | `:97` | 提示 59 单位 = 1448 px（**超行宽被截断**） | 缩短为 **`方向键选择 · 确定连接 · 返回键回上一级`**（= 31 单位 ≈ 750 px ✅） |
| E2 | `:185` | 动态提示含 SSID，最长可达 1500+ px | 缩短为 **`当前：<SSID> · 确定连接 · 长按忘记`**，或 SSID 用 `Ui.ellipsize(connected, 12)` |
| E3 | `:113` + `:134` | `1500` + `2000` ms 刷新（D5） | 改为 **`10000`** ms；并在 `refresh()` 里**先比较 `rows` 内容再 `setItems`**（内容不变就不 `notifyDataSetChanged`） |
| E4 | `:172-175` | 永远显示"（正在扫描…）" | 加计时：`nets` 为空且距首次刷新 > 8 秒 ⇒ 显示 **"没有搜到网络 · 确定键重新扫描"** |
| E5 | `:522` | `Ui.key(host, ch, 76, 52)` | **`Ui.key(host, ch, 80, 56)`**（480 dp 机用 `72, 56`） |
| E6 | `:545-575` | 功能键 `110/110/130/110/110` | **统一 `88 × 56`**（480 dp 机用 `84 × 56`）★ 修 §1.6 的字母模式溢出 |
| E7 | `:579-584` | `requestFocus()` 对未 attach 的键 | 改 `first.post(new Runnable(){ ... requestFocus(); });` |
| E8 | `:491` | `box.setPadding(dp(14), dp(10), dp(14), dp(10))` | `Ui.dp(host, Ui.ROW_PAD_X)` / `Ui.dp(host, 10)` |
| E9 | `:486` | `ellipsize(ssid, 26)` | **`22`** |
| E10 | `:35` | `private final LinearLayout root = null;` | **删除** |
| E11 | `:166` + `:339` | `position - 2` 隐式约定（G9） | 加 `private static final int FIRST_NET = 2;` |
| E12 | `:186-191` | 页内 flash 提示 ✅ | 保留（做法正确） |

### F. `src/com/jdread/elderhome/BluetoothPage.java`（新增文件）

| # | 位置 | 现状 | 改为 |
|---|---|---|---|
| F1 | `:128` | 提示 61 单位 = **1489 px**（超行宽被截断，且是全项目最长） | **`方向键选择 · 确定执行 · 长按取消配对`**（= 37 单位 ≈ 903 px ✅ 单行放得下） |
| F2 | `:113` | `ROW_GAP` ✅ | 若 `Ui.ROW_GAP` 改 6，这里自动跟随 ✅ |
| F3 | `:146-167` | `2500` + `3000` ms 刷新（D6） | 改为 **`10000`** ms，且内容不变不 notify |
| F4 | `:317` 区域 | 与 `WifiPage` 同样的 `position - 2` 隐患（G9） | 加 `FIRST_DEVICE` 常量 |
| F5 | `:322-323` | 两个分组头（各约 42 dp，§1.7） | 列表**最多 6 行**，或改成"已配对/附近"分两次显示，避免 720 dp 溢出 |
| F6 | `:38-40` | `PROFILE_HEADSET/A2DP/INPUT` 三个常量 | 逐行核对是否真的被 `connect/disconnect` 使用；未用则删 |

### G. `AndroidManifest.xml`

| # | 位置 | 现状 | 改为 |
|---|---|---|---|
| G1 | `:13-14` | `BLUETOOTH` + `BLUETOOTH_ADMIN` **已声明** ✅（我最初读到 `:9-15` 时这两个权限还不存在，是审查期间补上的） | 保持不变 |
| G2 | `:23-37` `HomeActivity` | `android:launchMode="singleTask"` + `HOME`/`LAUNCHER` 类别 | ✅ 正确 |
| **G3** | `BluetoothPage.java` 的 `adapter.enable()` / `adapter.disable()` | **Android 4.4 上 `BluetoothAdapter.enable()` 是隐藏 API（`@hide`），普通应用调用会返回 `false` 并被 SELinux/权限检查静默拒绝**（不抛异常） | 必须显式判断返回值：`if (!ok) { say("系统拒绝开启蓝牙 · 请到系统设置里开"); }`。否则这一行按下去**完全没有反馈**（= 又一处"按了没反应"） |
| G4 | `:5` | `versionName="6.0"`（`Ui.java:35` 注释已自称 v6.1） | 改为 **`"6.1"`**、`versionCode` 12（避免"代码是 6.1、包版本是 6.0"的混淆） |

> **说明**：`getBondedDevices()` / `startDiscovery()` / `getProfileProxy()` / `getRemoteDevice()` 只需要 `BLUETOOTH`（+ADMIN），这些**现在是通的 ✅**；
> 另需注意 `BluetoothDevice.ACTION_FOUND` 广播在 Android 4.4 上是**受保护广播**，普通应用**可以注册但收不到**（需要 `BLUETOOTH_PRIVILEGED`）⇒ `BluetoothPage.java:69-75` 的 `rssi` 收集很可能永远为空，建议在真机验证时确认"附近设备"列表是否能刷出来。

### H. 资源文件

| # | 文件:行 | 现状 | 改为 |
|---|---|---|---|
| H1 | `res/drawable/row_focused.xml:5` | `stroke 5dp`（非焦点态 1dp） | **`1dp`**（只靠颜色区分）；**若保持 5dp，必须给 `Ui.row()` 的 `ROW_PAD_X` 减 5 补偿，否则焦点行文字比非焦点行内缩 5dp = 9.4px** |
| H2 | `res/drawable/btn_focused.xml:5` | `stroke 6dp` | **`1dp`**（同 H1） |
| H3 | `res/drawable/row_focused.xml:6` | `corners 3dp` | **`4dp`**（与 `btn_focused` 统一） |
| H4 | `res/drawable/row_normal.xml:4` | `stroke 1dp #CCCCCC` | **`1dp #999999`**（与 `btn_normal.xml:4` 统一；`#CCCCCC` 在墨水屏上几乎不可见，是"行糊成一块"的元凶之一） |
| H5 | `res/layout/item_book.xml:5` | `android:layout_height="72dp"` | **`64dp`**（与 `Ui.ROW_H` 同值） |
| H6 | `res/layout/item_book.xml:10` | `android:textSize="24sp"` | **`18sp`**（与 `Ui.S_ROW` 统一；**必须与 H5 同改**） |
| H7 | `res/layout/item_book.xml:7-8` | `paddingLeft/Right = 14dp` | **`18dp`**（与 `Ui.ROW_PAD_X` 统一） |
| H8 | `res/values/styles.xml:13-22` | 整段 `ElderButton`（0 引用，34sp） | **删除整段**（或改成注释"按钮统一走 `Ui.button()` / `@drawable/btn_bg`"） |
| H9 | `res/values/ids.xml` | 7 个 id（0 引用） | **删除整个文件**，或把 `HomeActivity.java:377-381` 的 1001-1005 改回 `R.id.btn_*`（二选一，**不要两套并存**） |
| H10 | `res/values/strings.xml:4-14` | `entry_*` / `loading` / `share_*` / `back` 全 0 引用 | 只保留 `app_name` |
| H11 | `AndroidManifest.xml:5` | `versionName="6.0"`（`Ui.java:35` 注释已自称 v6.1） | 改为 **`"6.1"`** 并 `versionCode` 12（避免"代码是 6.1、包版本是 6.0"的混淆） |

### I. `src/com/jdread/elderhome/TextReaderActivity.java`（阅读器与桌面统一）

| # | 位置 | 现状 | 改为 |
|---|---|---|---|
| I1 | `:183` | `titleBar.setTextSize(16)` | `Ui.S_SUB`（15）或 `Ui.S_ROW`（18） |
| I2 | `:194` | `statusBar.setTextSize(14)` | `Ui.S_HINT`（13） |
| I3 | `:225` | `finishedBlurb.setTextSize(16)` | `Ui.S_SUB`（15） |
| I4 | `:272` | `tv.setTextSize(20)`（`boxTitle`） | `Ui.S_TITLE` |
| I5 | `:283` | `lv.setDividerHeight(0)` | `Ui.dp(this, Ui.ROW_GAP)`（并保留 `setDivider(null)`） |
| I6 | `:184/195/226/273` | 4 套不同上下 padding | 统一 `setPadding(padX, 12, padX, 6)`，并做下限保护：`int px = Math.max(Ui.dp(this, Ui.PAD_X), cfg.marginX);`（修"marginX 调到 0 时文字贴屏边"） |
| I7 | `:497` | 菜单项 21 全角字 | 缩短为 **"阅读设置（字号/行距/边距）"**（13 字） |

---

## 5. 关键结论摘要

| 维度 | 结论 |
|---|---|
| **拥挤** | v6.1 把间距放宽（`PAD_X` 16→24、`ROW_H` 56→64、`ROW_GAP` 2→5）**方向正确**，代价是单屏行数从 ~10.7 降到 ~8.7。**唯一真正溢出的是 `关于设备`（8 行 = 719.0 dp，只剩 1 dp 余量）** 和**新增的 `BluetoothPage`（≥7~8 个设备时溢出）**。 |
| **`RIGHT_COL` 170→190** | ✅ **改对了。** 实测右状态真实值峰值 315 px，170 dp = 319 px **只余 4 px**；190 dp = 356 px 留 41 px。但**仍有两个字面量溢出**（`确定键（再按一次确认）` 371 px、`990 MB（可用 412 MB）` 360 px），需同时改文案。 |
| **`AUTHOR_COL` 150→140 / `PROGRESS_COL` 110→105** | ✅ **两个值都合理**（作者名 3~4 字为主、进度值域峰值仅 84 px）。但 `PAD_X+8`、`ROW_PAD_X+4`、`RIGHT_COL+20` 共吃掉 32 dp ⇒ **书名从 252 dp 掉到 243 dp**（480 dp 机只剩 **8.4 字**）。建议再 `AUTHOR_COL→120`、`PROGRESS_COL→100`，并把 `HomeActivity.java:514` 的 `ellipsize(..., 22)` 改成 **16**。 |
| **一致性主干** | ✅ **21 个页面的「左标题 + 右状态」和「页面栈返回」是全一致的**，`RowAdapter` 统一出行的设计是对的。 |
| **一致性破口** | ① `Ui.java:20` 的规范注释仍是旧值（16/56/14/2），**规范文件自己失真**；② **首页 `pageTitle` 在 `crumb` 之前**，与其余 20 页相反；③ **`item_book.xml` 整个文件（72dp/24sp/0 间距）在规范之外**，阅读器比桌面"大一号"；④ 27 处硬编码 dp + 9 处硬编码 sp 绕过 `Ui`。 |
| **对齐细节** | 详情弹层行高 **44 dp**（列表是 64）、弹层左右 **16 dp**（页面是 24）、焦点黑框 **5dp/6dp** 两套且**比非焦点态宽 4~5 dp ⇒ 文字会横跳 9.4 px**。 |
| **「按了没反应」** | ① `HomeActivity.java:732` 传输页**假列表**（能高亮、确定键无反应）；② `HomeActivity.java:674` / `WifiPage.java:582` 对未 attach 的 View 调 `requestFocus()`（弹层/键盘可能没有焦点）；③ `ReaderSettingsPage` 长按确定 = 先 +1 再 −1（净效果"没反应"）；④ 文件页空目录按确定无反馈；⑤ `open()` 找不到 page id 时静默返回。 |
| **★ 最需马上修** | ① **`HomeActivity.java:732` 的"假列表"**（传输页用系统 `ListView` + 无 `setOnItemClickListener` ⇒ 能高亮、确定键无反应）；② **`HomeActivity.java:674` 与 `WifiPage.java:582` 对未 attach 的 View 调 `requestFocus()`** ⇒ 弹层/密码键盘可能"没有焦点框、按确定没反应"；③ **`关于设备` 只剩 1 dp 余量**（8 行 = 719.0 dp / 视口 720 dp）⇒ 只要 `S_TITLE` 一改 24 或 `PAD_Y` 一动就溢出。 |
