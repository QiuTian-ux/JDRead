# 阶段 30 · 抗锯齿 + WASD 全界面可用

日期：2026-09-30 21:40–21:55
用户反馈：**"加个抗锯齿让显示效果更上一层楼"**、**"wasd 在目录界面/菜单界面/选完书的退出界面都不管用，只能用上下左右"**。

---

## 一、WASD 为什么在那些界面失灵（根因）

我们有两套按键通路：
1. **自绘界面**（首页网格、阅读正文）→ 走 `KeyRouter.actionOf()`，W/A/S/D 天生就在表里 ✓ 所以能用；
2. **Android 框架控件**（目录/菜单/设置/详情弹窗里的 `ListView`、`Button`）→ 它们只认**标准键码**
   （`DPAD_UP/DOWN/LEFT/RIGHT`、`ENTER`、`BACK`）✗ —— 于是 WASD 到这些界面就"没反应"。

**修法（一处统一翻译）**：`KeyRouter.asStandardKey(keyCode)` 把 W/S/A/D/CTRL_LEFT/G/ESC/H/空格
翻成标准键；`HomeActivity` 和 `TextReaderActivity` 各自在 `dispatchKeyEvent()` 里先过这张表
（`EditText` 有焦点时不翻译，免得把字母吃掉）。

### 踩到的坑：合成的 KeyEvent 框架不吃

第一版是"翻好键码 → `new KeyEvent(..., 新键码, ...)` → 丢给 `super.dispatchKeyEvent()`" ✗
—— 真方向键能让列表走选中，**合成事件不行**（列表收到了、`pressed` 也变了，但选中不动，实测对比截图字节完全相同）。

正确做法（现在这版）：翻译后**直接调用**
① 焦点控件的 `onKeyDown/onKeyUp`（列表/按钮自己处理）→ ② 本 Activity 的状态机 → ③ 最后才兜底给框架。

## 二、抗锯齿：改了哪些地方

| 位置 | 改动 | 效果 |
| --- | --- | --- |
| 正文画笔 | 原本 `smooth=1` 已开 `ANTI_ALIAS_FLAG`；**补 `setDither(true)`** | 抗锯齿产生的中间灰在 16 级灰墨水屏上过渡更自然，不出现硬台阶 |
| **漫画页图片** | `drawBitmap` 原本**不传 Paint**（无过滤）→ 新增 `imagePaint()`：`setFilterBitmap(true)` + `setAntiAlias(true)` + `setDither(true)` | 缩放后的图片不再呈阶梯状，线条更顺 |
| 高光圆角灰带 | `Paint` 加 `setAntiAlias(true)` + `setDither(true)` | 圆角不再有毛边 |
| 标记光标黑框 | 同上 | 框线平滑 |
| UI 自绘画笔（`Ui.java`） | 改成 `new Paint(ANTI_ALIAS_FLAG \| DITHER_FLAG)` | 焦点框、分隔线平滑 |

> 说明：文字的抗锯齿本来就有（「显示平滑」开关，默认开）；这轮补的是**自绘图形元素**和**图片缩放过滤**，
> 以及"让抗锯齿灰阶在 16 级灰面板上更自然"的抖动。

## 三、真机验证（WASD）

| 界面 | 操作 | 结果 |
| --- | --- | --- |
| 首页 | S×1 | 焦点从「继续阅读」走到「书库」✓ |
| 书库 | S×2 | 焦点走到第 2 本书（test）✓ |
| 图书详情弹窗 | S×1 | 「继续阅读」→「返回」高亮 ✓（用户说的"退出界面" ✓） |
| 阅读菜单 | S×2 + W×1 | 焦点到「目录」（下两格再上一格）✓ |
| 目录 | W 打开、S×2 | 目录打开 ✓、选中项下移 ✓ |

`logcat` FATAL/ANR = **0**。诊断用的 `DSHKEY` 日志已在定稿版里删掉。

## 四、这轮踩的坑

1. **合成 `KeyEvent` 不生效**（见上）：凡是要让框架控件吃"改过的键码"，必须直接调用它的
   `onKeyDown/onKeyUp`，不能造事件重新派发。
2. **`@Override` 撞车**：把新方法插在原有的 `@Override` 与 `onKeyDown` 签名之间 →
   javac 报"`-source 1.6` 中不支持重复注释"（两个 @Override 贴到了同一个方法上）。
3. adb 注入按键**依旧会丢**：本轮多次出现"按了没反应"，靠 `logcat` 里的 `DSHKEY` 才能区分
   "翻译没生效"与"键没送到" —— 排障时**先加日志确认事件到达**，别急着改代码。
