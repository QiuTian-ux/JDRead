# 阶段 26 · P8 京东阅读彻底 ban + P9 Kindle（KPW4）质感排版

日期：2026-09-30 20:30–20:50
执行：DS（DeepSeek）
前置：GLM（ZCode）下午的会话已把白屏三连环/五键/WiFi 页返回行/睡眠屏合并做完并留了交接文档
用户指令：**"现在先把京东阅读彻底banned掉然后想尽办法还原kindle的kpw4读书同款质感"**

---

## 一、P8：京东阅读彻底 ban（完成）

### 关键发现：`pm block` 在 Android 4.4 上可用，且不需要 root

| 试过的命令 | 结果 |
| --- | --- |
| `pm disable-user com.onyx.jdread`（不加 su） | ❌ 静默失败（shell 没权限；以前是靠 su 才成功） |
| `pm hide com.onyx.jdread` | ❌ 4.4 无此子命令 |
| `pm clear-package-preferred-activities` | ❌ 4.4 无此子命令 |
| **`pm block com.onyx.jdread`** | ✅ **成功**：`new blocked state: true`（写入 package-restrictions.xml，重启保持） |

`pm block` 的语义 = 该包对用户不可启动、不收广播 → 正是我们要的"ban"。

### 执行与验证

```powershell
pm block com.onyx.jdread → blocked=true
am force-stop com.onyx.jdread
am start -n com.onyx.jdread/.main.activity.HomeActivity → "Error type 3"（起不来 ✅）
adb reboot                     # 让 AMS 重建 home 任务（原来钉在京东阅读上）
```

重启后：

| 检查 | 结果 |
| --- | --- |
| 开机首屏 | **`com.jdread.elderhome/.HomeActivity`** ✅（截图 `ban-2-boot.png`，就是我们自己的桌面） |
| 任务栈 | 只有我们的 home 任务（`HOME_ACTIVITY_TYPE`） |
| 京东阅读 | `blocked=true`、进程数 **0**、`am start` 报 Error type 3 |
| 触摸禁用 | `event1` 仍为 `c---------`（开机脚本生效） |
| 前光 | 2（保持） |
| WiFi | 重启后不自动连（桌面显示"WiFi 已关闭"），手动连即可 |

**回滚**：`pm unblock com.onyx.jdread` + 重启一次。

> 附带事实：这台 ROM 上 **HOME 键（注入事件）本来就不切桌面**（重启前后一样，与京东无关）；
> 用户输入只有 5 个键、没有 HOME，所以不影响使用。隐式 HOME intent 已解析到我们。

## 二、P9：KPW4 质感排版（完成）

### 字体：不下载，设备自带

本来准备从 GitHub 找开源字体（Literata / 思源宋体），先查了设备：

```
/system/fonts/FZNewShuSong_GB18030-Z10.ttf   ← 方正新书宋（中文 Kindle 也是宋体）
/system/fonts/DroidSerif-Regular.ttf         ← 拉丁衬线
```

阅读器本来就有 4 个字体档（系统默认 / **方正新书宋** / 衬线 / 等宽）→ 直接用新书宋，零下载、零 License 风险。

### 改动清单（一次构建通过）

| 文件 | 改动 |
| --- | --- |
| `ReaderConfig.java` | 新增 Kindle 预设常量（42px / 行距 1.5 / 段距 0 / 6%-4% 留白 / 新书宋）、`kindle` 开关持久化、`applyKindle()`、`isKindleLayout()` |
| `TextReaderActivity.java` | ① 设置页新增 **「Kindle 排版」** 行（显示"已套用（KPW4 风格）/确定键套用"，`ROW_KINDLE=15`，返回行顺延到 16）；② Kindle 式页脚 `第 x / y 页 · 章节 · 42%`（并去掉"目录 N 条/A-D 翻页"这类开发期提示）；③ 边框底部 **3px 进度条**（宽度=百分比，漫画模式自动隐藏）；④ 顶栏只留书名；⑤ **章首页顶部留白 1.4 行**（`kindleTopGap()`，分页高度与绘制位移同源，不会把末行挤出屏幕）；⑥ **翻到新章第一页整屏刷新一次**（`RefreshController.fullRefresh`，只在 Kindle 模式）。 |

### 真机验证

- `kindle-4-page.png`（TXT 末页）：顶栏只有书名；正文宋体、首行缩进 2 字、无段间距；页脚 `第 8 / 8 页 · 终章 归来 · 98%`。
- `kindle-5-epub.png`（真实商业 EPUB3 正文页）：6% 左右留白 + 1.5 行距 + 宋体正文，页脚 `第 2 / 3 页 · 封面 · 0%`（总页数在后台分页完成后会继续补齐）。
- ANR/FATAL = 0。

### 与 Kindle 的对照（诚实版）

已做到：衬线中文字体、字号档、1.5 行距、首行缩进、无段间距、宽留白、章节居中加大、章首留白、章首整屏刷新、极简页眉、页码+百分比+进度条。

**还没做到**（下一步可做）：
1. **标点悬挂/避头尾 + 挤压**——Kindle 的中文排版会做标点避头尾与行尾挤压，我们没做（需要自己写行布局逻辑）；
2. **字重微调**——Kindle 会用轻微加粗改善墨水质感，我们只有"常规/加粗"两档（可加"半粗"）；
3. **书内插图**——我们只抽文字，图片整页跳过（EPUB 内嵌图 P10 可做）；
4. **字体族切换**（Kindle 可在 Bookerly/Ember 等之间切）——我们是 4 档固定字体。

## 三、用户反馈"字号有毛病、排版很乱" → 量出来两个真 bug 并修掉（20:40–20:50）

用户反馈后先**用像素量**（脚本 `D:\jdread\device-tmp\measure_page.py`：行投影求基线间距、列投影求页边距、字符块估算字宽），
量出来的结果比肉眼判断靠谱得多：

| 项 | 修前实测 | 应该 | 修后实测 |
| --- | --- | --- | --- |
| 行距（基线间距） | **89–90 px**（= 2.14 倍字号 ✗） | 字号 42 × 1.5 ≈ 63 px | **63–65 px** ✅ |
| 段落之间的空白 | **180 px**（= 多出整整一行 ✗） | 0（Kindle 用首行缩进区分段落） | **0** ✅ |
| 每页行数 | 11 行 | ≈20 行 | **20 行** ✅ |
| 页边距 | 6.1% / 7.2% | 6% / 6% | 6.1% / 6.7% ✅ |
| 字高 | 38–39 px（对 42px 字号正常） | — | 38–39 px ✅ |

### 根因与修法

1. **行距语义错了**：配置里的 `lineSpacing` 被直接当成 `StaticLayout` 的 `spacingMult` ——
   而它乘的是**字体自带行高**（本机方正新书宋 ≈1.42×字号），所以设 1.5 实际得到 ≈2.14 倍。
   → 新增 `spacingMult()`：`spacingMult = lineSpacing × fontSize / (descent - ascent)`，
   让 `lineSpacing` 变成 **"行距 = 字号 × 倍数"** 的 Kindle 语义（1.5 = 1.5 个字高）。
2. **EPUB 抽出的正文段落之间带空行**：`XhtmlText` 把 `<p>` 换成换行，源码里的缩进换行也留着 →
   段间出现 2 个换行 → 渲染成一整行空白（90px）。Kindle 预设里"段间距 = 0"管不到它（那是文本层的空行）。
   → 新增 `normalizeParagraphs()`：加载正文时把**2 个以上连续换行（含中间的空白）收敛成 1 个**，
   TXT / EPUB 都过一遍；段落间距从此只由「段间距」设置控制。

### 修后效果

- `fix-2-after.png`（真实商业 EPUB 正文页）：20 行/页，行距 63–65px，段间无空行、靠首行缩进 2 字区分，
  页脚 `第 7 / 444 页 · 封面 · 1%`。
- `fix-3-chapter.png`（跳章后的页面）：`第 149 / 444 页 · 1911年6月2… · 34%`，排版稳定。

> 顺带解释一个"看起来像 bug"的现象：EPUB 前 16115 个字符都算「封面」——
> 那是**书自己的目录映射**（nav 里 封面 指向第一个正文文件，序/第一章 从 16115 开始），
> 我们按"当前偏移落在哪条目录项之后"显示章节名，与 Kindle 的做法一致，不是我们的 bug。

## 四、本轮踩的坑

1. **`am start` 拉不起阅读器了**：`TextReaderActivity` 未导出，以前靠 `su -c` 直启；现在 su 断了 →
   只能从桌面（书库 → 详情 → 继续阅读）进书。测试脚本已改成走 UI 路径。
2. **pwsh 里 `& $adb` 变量偶发失效**（同一段脚本有时能跑、有时报"无法将路径识别为 cmdlet"）→
   改成写一个 `D:\jdread\device-tmp\a.cmd` 包一层 adb，脚本里直接调它，稳定了。
3. **PowerShell 字符串插值坑**：`"try$i: ..."` 会被当成盘符引用 → 必须写 `"try ${i}: ..."`。
4. 设备重启后 **WiFi 不会自动重连**（桌面显示"WiFi 已关闭"），要手动连。

## 五、交接文档

按用户要求新建了 `D:\jdread\交接\`：

| 文件 | 内容 |
| --- | --- |
| `00-一分钟交接.md` | 项目概览 / 东西在哪 / 构建装机三步 / 验证纪律 / 硬约定 |
| `01-项目现状与进度.md` | P0–P9 状态表 + P8 ban 全流程（可复现）+ P9 Kindle 对照表 |
| `02-踩坑与责任人.md` | **A 毁数据类 / B 误判类 / C 已趟平类 / D 两个模型的责任小结**，每条标注 DS 还是 GLM 踩的 |
| `03-设备操作手册.md` | adb 命令、五键操作表、危险操作与回滚、设备路径、测试素材 |
| `04-待办与决策点.md` | 等用户拍板的 5 件事、已知限制、回归清单、文件索引 |
