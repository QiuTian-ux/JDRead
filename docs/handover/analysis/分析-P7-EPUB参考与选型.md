# 分析 · P7 —— EPUB/CBZ 内核：参考项目与选型

- 调研时间：2026-09-30（所有「最近提交」为当日拉取 GitHub 提交 Atom 源得到的真实时间戳）
- 目标环境（采信）：JDRead 电纸书，Android 4.4.2 / API 19，Dalvik，1072×1448 黑白电子纸，触摸永久禁用（只有物理键 + 蓝牙键盘）
- 现有工程：`D:\jdread\ElderHome\`（javac `-source 1.6 -target 1.6`、build-tools 19.1、无 AndroidX/Gradle，第三方 jar 仅 `zxing-core-3.3.0.jar`）
- 本次只做调研与文档，未改任何代码、未连接设备（未执行 adb）
- 取证方式：`raw.githubusercontent.com` 直读源码/构建文件 + `github.com/<repo>/commits/<branch>.atom` 提交源；凡未能直读取证的条目一律标「未核实」，**不编造 API 名与版本号**

---

## 一、结论摘要（≤10 行）

1. **推荐路线 A（自写 ZIP + XmlPullParser → 纯文本）**，并把它做成"再喂给现有 StaticLayout 分页"的内核：现有 `TextReaderActivity` 已是「String + 字符偏移 + 懒分页」，EPUB 内核只需产出同样的 String 与章节目录，改造面最小、零依赖、零 License 风险。
2. 库路线里**只有 epublib / documentnode-epub4j 有资格进 API19 候选**（纯 Java，README 明确写 "core runs both on android and a standard java environment"）；但 epublib 仓库无 LICENSE 文件、Android 上有已知崩溃报告，documentnode/epub4j 的 Java 目标版本**未核实**，需先做 Dalvik dex 验证。
3. **Readium 全线出局**：kotlin-toolkit 的 `gradle.properties` 实测 `android.minSdk=24`（Android 7.0），且强依赖 AndroidX/Kotlin 协程；旧 C++ 版 readium-sdk 已弃用、需 NDK，并有 "Cannot use Readium SDK on Android prior to 4.3" 的 issue 标题。
4. **FolioReader-Android 出局**：Java+Kotlin、JavaScript 占比最高（网页视图渲染）、仓库 2023-10 后无动静，且它是完整 App 框架（AndroidX + 自己的 UI）。
5. **legado（开源阅读）不能作为参考源**：仓库 main 分支当前内容**只剩一份侵权公告与删除说明**（2026-05-27 最后一次提交即「公告」），源码已下架。
6. **路线 C（WebView 渲染 XHTML）不建议**：本机 4.4.2 的 WebView 是 Chromium 30/33 级别（Chromium 30 自 4.4 起、Chromium 33 自 4.4.3 起）；电纸屏 + 无触 = 翻页必须靠按键，而 WebView 会自行消费方向/翻页键，且滚动/重绘在电子纸上残影极重。留作"复刻版式"的备选，必须先过验证 A4。
7. **路线 B 若要用库，做"只用解析部分"**：拿 epublib/documentnode-epub4j 读 OPF/spine/NCX，正文仍走自写 XHTML→Text 转换（库的 `Resource.getData()` 给的是 HTML，直接丢给 StaticLayout 会显示标签）。
8. CBZ 是 ZIP 包图片：**不需要任何库**，与 EPUB 共用 ZIP 内核，图片用 `BitmapFactory` + `inSampleSize` 转屏幕尺寸位图，翻页即换图。
9. 工作量估值（一人，含真机验证）：A ≈ 3–5 天到"能读常见 EPUB"；B ≈ 2–4 天但外加 License/体积/兼容不确定性；C ≈ 5–8 天且风险最高。**CBZ 另计 0.5–1 天（依赖路线 A 的 ZIP 内核）。**
10. 必须先验证的 4 件事：A1 设备上 `ZipFile`+`XmlPullParser` 可用、A2 章节文本切分与偏移换算一致、A3 图片解码内存上限、A4（仅路线 C）WebView 按键可达性与刷新观感。

---

## 二、候选解析方案表格（EPUB）

| 方案 | URL | License | 最低 API / Java | 最近提交（2026-09-30 实测） | 能在 4.4/API19 上跑？ | 坑 |
|---|---|---|---|---|---|---|
| psiegman/epublib | https://github.com/psiegman/epublib | **无 LICENSE 文件**（仓库根目录探测 404；Maven 侧常标 LGPL，**未核实**） | 纯 Java 库，无 `android:minSdkVersion`；Java 目标版本未核实（历史版本可用 1.6 编译） | 2024-01-19 | 理论可以（README 明写 core 兼容 Android），但需 dex 验证 | 仓库多年近乎停更、无 License 文件（法务不明）；Android 上的崩溃报告（见 https://stackoverflow.com/questions/4799204/epublib-crashing-in-android ）；SLF4J 依赖需剔除 |
| documentnode/epub4j（epublib 的活跃分支） | https://github.com/documentnode/epub4j | **Apache-2.0**（直读 LICENSE 头部确认） | 去掉 SLF4J、Gradle Kotlin DSL 构建；**Java 目标版本未核实**（新分支可能已用 Java 8+ 语法） | 2026-06-16 | 待验证（README 明确 "The core runs both on android and a standard java environment"） | 需确认 jar 能否被 dx 19.1 接受、方法数/Dalvik 上限；工具模块（swing 视图）不能上 Android，只能取 core |
| grimmory-tools/epub4j | https://github.com/grimmory-tools/epub4j | **AGPL-3.0**（直读 LICENSE 头部确认） | 未核实 | 2026-09-18（仍在活跃修安全与解析问题） | 功能最强，但**许可不可接受**（AGPL 对自研分发是硬约束） | 功能最全（校验/修复/规范化/转 kepub），但 AGPL 一票否决；仅可读思路 |
| myj365/epub4j（国内分支） | https://github.com/myj365/epub4j | Apache-2.0（**未核实**，需读 LICENSE） | **Java 17**（pom.xml 实测 `maven.compiler.source=17`）+ dom4j 依赖 | 2025-08-08 | **不能**（字节码版本 + dom4j 都超 API19 环境） | 中文文档友好，但技术栈完全不符 |
| Readium kotlin-toolkit（Readium Mobile，当前主线） | https://github.com/readium/kotlin-toolkit | BSD-3-Clause（文件头确认） | **android.minSdk=24 / compileSdk=37**（`gradle.properties` 实测，版本 3.4.0） | 2026-09-11（v3.4.0） | **不能**（minSdk 24 = Android 7.0；且 AndroidX + Kotlin 协程） | 与现有「无 AndroidX、javac 1.6」工程根本冲突；仅可作架构参考 |
| Readium 旧 Readium-2（Readium Architecture） | https://github.com/readium/readium-2 | BSD-3-Clause（org 统一） | 架构文档仓库，不含可编译 Android 产物 | 2026-07-15 | 不适用 | 手机侧实现已迁移到 kotlin-toolkit / swift-toolkit；旧链接 `readium/readium-mobile-android`、`readium/readium-kotlin-toolkit` 均 404 |
| Readium SDK（C++ 内核，旧版） | https://github.com/readium/readium-sdk | BSD-3-Clause（**未核实**，仓库已归档/不可直读） | 需 NDK 编译；issue 标题即 "Cannot use Readium SDK on Android prior to 4.3 (API version 18)" | 仓库已归档（原 issue/README 直读 404） | 勉强（API19 > 18），但体积/构建/维护成本极高 | 需自己交叉编译 .so；已停止维护，无社区支持 |
| readium-shared-js（Web 渲染引擎） | https://github.com/readium/shared-js | BSD-3-Clause（LICENSE 直读确认） | 需浏览器/WebView 环境 | 2022-12-15（仓库已归档） | 只能在 WebView 里跑 → 见路线 C 的全部问题 | 已归档；依赖 Node 构建工具链，产出巨大 |
| **FolioReader-Android** | https://github.com/FolioReader/FolioReader-Android | BSD-3-Clause（GitHub 元数据） | 未核实（Kotlin/Java 混合、AndroidX） | 2023-10-10 | 不建议（是完整阅读器 App 框架，不是可剥的解析内核） | 仓库语言统计以 JavaScript 为主 → 渲染靠 WebView；引入等于重写自家 UI 与按键层 |
| **不用库：`java.util.zip` + `android.util.Xml`/XmlPullParser 自写** | 官方文档：https://developer.android.com/reference/java/util/zip/ZipFile 、https://developer.android.com/reference/org/xmlpull/v1/XmlPullParser （KXmlParser 随 `android.jar`，API 1 起可用） | 无第三方依赖（仅 Android 平台 API） | **API 1+**（`ZipFile`、`XmlPullParser`、`BitmapFactory` 均为平台 API） | 不适用（自己维护） | **可以**，且与现有构建链完全一致 | 坑在"书的内容"而非 API：EPUB2/3 差异、NCX/nav 双目录、XHTML 非良构、实体、编码声明、内存上限——见第四、五节 |

> 备注：`psiegman/epublib` 的 GitHub 元数据（2026-09-30 实测）为 1124 stars、默认分支 `master`、2024-01-19 最后推送；仓库根目录无 LICENSE/COPYING/license.txt（三次探测均 404），因此"LGPL"说法在本次调研中**未获一手证据**，选用前必须自行确认授权。

---

## 三、可参考的开源「按键式 / 电子纸」项目

| 项目 | URL | License | 最低 API | 最近提交 | 与本项目的相关性 |
|---|---|---|---|---|---|
| KOReader | https://github.com/koreader/koreader （Android 外壳：https://github.com/koreader/android-luajit-launcher ） | AGPL-3.0（COPYING 直读确认） | Android 外壳 `ext.minSdk = 18`（`build.gradle` 实测，compileSdk 30 / AGP 8.4.2 / Kotlin 1.9.24） | 2026-09-29（主仓）；2026-09-15（Android 外壳） | **最高**：无触屏按键翻页、电子纸刷新、EPUB 分页（crengine）全都在里面 |
| Cool Reader | https://github.com/buggins/coolreader | GPL（**未核实**，仓库根未直读到 COPYING） | `minSdkVersion 4` / `targetSdkVersion 35`（`android/app/build.gradle` 实测，compileSdk 35 + NDK/CMake） | 2026-07-25 | 高：Java 阅读器 + 电子纸屏适配层，`ReaderView.onKeyDown` 里对 `DPAD_*`/`VOLUME_*`/`BACK` 有专门处理；`EinkScreen` 有 `Clear/Fast/Active/A2` 四种刷新模式 |
| inkOS | https://github.com/gezimos/inkos | GPL-3.0（LICENSE 直读确认） | 未核实 | 2026-06-09 | 中：文字型、电子纸友好的**启动器**（可看"启动器怎么排版与翻页"） |
| InkBoard | https://github.com/kuaner/inkBoard | 未核实（默认分支 `main`，根目录无 LICENSE；README 未写） | 未核实（参考机 RK3566 / Android 11） | 2026-09-11 | 中：只做黑白、少动画、**手动翻页**、无涟漪无惯性列表；"全刷间隔 = 每 N 次局部刷新后全屏 1 次（50/100/200/300/500 档）"的工程取值可直接借用 |
| FBReaderJ | https://github.com/geometer/FBReaderJ | GPL（**未核实**） | 清单实测 `minSdkVersion=5`、**`maxSdkVersion=10`**、`targetSdkVersion=9` | 2017-06-11（事实停更） | 低：代码老但"无触屏键盘导航"的骨架仍可读；`maxSdkVersion=10` 意味着在 API19 上要靠改清单才能装 |
| modificator/E-Ink-Launcher | https://github.com/modificator/E-Ink-Launcher | 未核实 | 未核实 | 2019-05-05 | 低：本机现用桌面即它，且已实测**完全不支持焦点导航**，只能当反面教材 |
| legado（开源阅读） | https://github.com/gedoor/legado | — | — | 2026-05-27 | **不可用**：main 分支当前只剩侵权公告，源码已删除 |

### 3.1 按键导航（无触屏）的通行做法

- **中性键位 + 语义分层**：KOReader 不在设备层绑定"左=上一页"，而是在设备定义里把物理码映射成中性名（如 Kindle 设备层 `self.input.event_map[65] = "RPgFwd"`，以及 `[104] = "RPgFwd"` / `[109] = "RPgBack"` 这类按键码→动作名的映射），再由阅读模块用动作名绑定：
  - `key_events.GotoNextPage = { { "RPgFwd", "LPgFwd", next_key, " " } }` → 下一页
  - `key_events.GotoPrevPage = { { "RPgBack", "LPgBack", prev_key } }` → 上一页
  - 另有 `Down`/`Up` → `GotoPosRel`（行级滚动）、`1..4` → 百分比跳转；并用 `Device:hasFewKeys()` 决定"键少时不占用方向键"。
  - 这与本项目已沉淀的「keylayout 只映射成中性方向键 → KeyRouter 语义动作 → 页面 onAction」完全同构，**说明现有按键架构方向正确，EPUB 阶段不需要改按键层**。
- **Cool Reader** 在 `ReaderView.onKeyDown` 里集中处理 `DPAD_UP/DOWN/LEFT/RIGHT/CENTER`、`VOLUME_UP/DOWN`、`BACK`、`ENDCALL`，并定义了 Nook 专用键码常量（`NOOK_KEY_PREV_LEFT=96`、`NOOK_KEY_NEXT_RIGHT=97` 等）——即"设备私有键码 → 统一动作"的老式做法，可作兼容性清单参考。
- **方向键的第二种用途**：KOReader 保留 `Up/Down` 做行滚动、`Left/Right` 做翻页（并有 "Use left and right keys for page turning" 这类开关型 PR），印证了"同一份方向键在不同场景解释不同"是这类设备的常规设计。

### 3.2 电子纸刷新策略

- **Cool Reader**：抽象出 `EinkUpdateMode { Clear(0), Fast(1), Active(2), A2(4) }`，接口形状为 `setupController(mode, updateInterval, view)` / `refreshScreen(view)` / `getUpdateMode()`，在 `ReaderView` 里 `mEinkScreen.refreshScreen(surface)`，并对某些设备把刷新延迟投递到 UI 线程（`postGUI(..., 400)`）。→ **"局部快刷 + 定期全刷"的通用模型**，与本项目现有 `RefreshController`（已实测"绝不要写 `/sys/class/graphics/fb0/blank`"）是同一思路，只是实现入口不同。
- **InkBoard**：把"全刷间隔"做成 `50/100/200/300/500` 五档，语义是**每 N 次局部刷新做 1 次全刷（不是秒）**，档位刻意偏大以免全刷过频；EPD 模式只在识别到有系统 EPD Provider 的机型上显示入口。
- **KOReader（Android）**：`frontend/device/android/device.lua` 里 `hasEinkScreen = function() return android.isEink() end`、`hasKeys = yes`，即"运行时探测是否电子纸、是否只有按键"，再据此切换交互与刷新策略。
- 对本项目的直接含义：**沿用现有 `RefreshController` 的"每 N 页全刷一次"即可**，EPUB/CBZ 不引入新的刷新路径；CBZ 看图页时全刷间隔应设得比正文更小（图片残影比文字明显）。

### 3.3 EPUB 分页

- **KOReader/crengine**：把 XHTML 排成"滚动文档 + 分页视图"，翻页是"视图相对位移"（`GotoViewRel, args = ±1`），章节跳转是 `GotoNextChapter/GotoPrevChapter`，位置另存**百分比 + 页内偏移**（`GotoPosRel`、`GotoPercent`）。→ 关键启示：**"位置"不要只存页号**；跨章节跳转要能落在"章节内字符偏移"上。
- **Cool Reader**：同样是"整本书排版 + 视图窗口"模型（`ReaderView` + 内部 position 属性），按键翻页即移动视图。
- **FBReaderJ**：老式"按段/按页切分 + 虚拟分页"（本项目早期 TXT 实现与它同源：`StaticLayout` 懒分页 + 页首偏移列表）。
- 对本项目的直接含义：现有 `pageStarts`（页首字符偏移）+ `toc`（章节偏移）这套东西**可以原样复用**，只要 EPUB 内核能把"多文件章节"拼成"可寻址的字符流"（见 5.2）。

---

## 四、三条路线评估

### 路线 A（推荐）：自写 `java.util.zip` + XmlPullParser，只取「文本 + 章节结构」

**做什么**：EPUB 当 ZIP 解；`META-INF/container.xml` 找 OPF；XmlPullParser 读 OPF（metadata/manifest/spine）与 NCX/nav；对 spine 里每个 XHTML 抽纯文本；每章文本带标题、偏移；投喂现有分页器。

**工作量（一人）**：
- ZIP + container + OPF + spine：0.5–1 天
- XHTML → 纯文本（块级标签换行、`<br>`、实体、去 script/style、编码声明）：1–1.5 天
- 章节列表（NCX / nav.xhtml 双支持 + 用 `<h1..h3>` 兜底 + 复用 `TxtToc` 正则）：0.5–1 天
- 跨章节偏移换算 + 阅读器接入 + 目录跳转：1 天
- 真机验证与脏书兼容：1–1.5 天
- 合计 **≈3–5 天**（不含 CBZ）

**坑（必须写进设计）**：
1. `ZipFile` 需要**真实文件路径**（`/sdcard/...`），`ZipInputStream` 只能顺序读 —— 用 `ZipFile` + `getEntry()` 随机访问更省内存。
2. 缺 `mimetype`/乱序 ZIP/UTF-8 标志位缺失的脏书要把 `new ZipFile(file, "GBK")` 或 `ZipFile(file, Charset)`（API 需注意）作为回退。
3. XHTML 常常不是良构 XML → **不要用 DOM**，用事件式 XmlPullParser + 容错状态机（标签不闭合别抛异常；也可"标签级正则 + 实体表"这种更土但更稳的方案）。
4. 实体：EPUB 内不能依赖外部 DTD，`&nbsp; &mdash; &ldquo;` 等命名实体要自建小表；`&#x...;` 直接查表。
5. 编码：读 XHTML 头 `<?xml encoding=?>` / `<meta charset>`；缺失时 UTF-8 优先、失败退 GB18030（与现有 `TxtText` 同样的判定口径）。
6. 内存：老设备别整本 `String`（超百万字的书会 OOM）→ **按章持有**，全局偏移用"章起始偏移表"换算。
7. EPUB3 的 `nav.xhtml` 与 EPUB2 的 `toc.ncx` 都要认，且 `href` 里的 `#fragment` 要能定位到章内位置。
8. 不解析 CSS/字体/图片——**版式丢失是设计取舍**（见"路线取舍"）。

### 路线 B：用库（epublib / documentnode-epub4j）

- 若只为"解 OPF/spine/NCX"，收益只有 2–3 天工作量；而代价是：jar 进 `dx` 的兼容验证、方法数/体积、License 明确性（epublib 无 License 文件 = 红线风险；grimmory 变体 AGPL = 不可用）。
- **建议：B 作为 A 的"对照实现"而非依赖**。若 A 在脏书上卡住，可把 documentnode/epub4j 的解析思路（Apache-2.0，可读）对照实现，而不是整包引入。
- 若确实要引库，则**只用它的 core 拿元数据/目录**，正文抽取仍用自写转换器（库给的是 HTML，直接进 StaticLayout 会显示标签）。
- 工作量：**≈2–4 天**，但风险不可量化（未验证的 Java 版本/字节码/Dalvik 兼容）。

### 路线 C：WebView 渲染 XHTML（评估结论：不推荐）

- **可用性**：本机 4.4.2 的 WebView 为 Chromium 30 级别（Android 4.4 起 = Chromium 30；4.4.3 起 = Chromium 33；4.4.4 部分机型可能更新）。来源：https://www.quirksmode.org/blog/archives/2015/02/android_webview.html
- **电纸刷新**：WebView 是"整幅位图重绘"的滚动视图，无法像自绘那样精确控制"局部刷新 vs 全刷"；滚动/惯性/动画在电子纸上会留下严重残影，且无法调用厂商 EPD 波形接口（本机也没有 EPD Provider）。
- **焦点与按键**：翻页必须靠按键。WebView 会自行消费 `DPAD_UP/DOWN/LEFT/RIGHT` 与 `PAGE_UP/PAGE_DOWN` 做内部滚动，宿主 `onKeyDown` 拿不到，也不能靠 JavaScript 可靠接管（**本项目明令禁止恢复 keybridge 那类"按键转触摸/注入"方案**）。→ 这条路线的核心难点在"按键可达性"，而不是渲染能力。
- **附加成本**：`loadDataWithBaseURL` 要让相对路径的图片/CSS 可解析（需 baseUrl 指向 `file:///` 或自建 ContentProvider）；文件路径与中文名要 URL 编码；WebView 实例化在 512MB 级设备上本身就吃内存。
- **何时才值得**：只有当你决定"要复刻原书版式（字体/缩进/插图排版）"时才考虑，且必须先做验证 A4。工作量 **≈5–8 天**，风险最高。

### 路线取舍（一句话）

本次目标是「**能读、能翻、能记进度**」，不是"版式还原"。因此 A（文本 + 章节）是唯一能在一周内交付且不引入新依赖/新 License 的路线；版式与插图留到 P8 用"章节内按 `<img>` 切页 + BitmapFactory 转屏幕位图"的方式局部增强。

---

## 五、路线 A 落地步骤

### 5.1 模块拆分（建议新增文件，全部 `final class` + 静态方法，风格对齐现有 `TxtText/TxtToc`）

| 模块 | 职责 | 说明 |
|---|---|---|
| `EpubZip` | `ZipFile` 打开、按名取流/字节、目录列举 | 与 CBZ 共用 |
| `EpubContainer` | 解析 `META-INF/container.xml` → OPF 路径 | XmlPullParser |
| `EpubPackage` | 解析 OPF → 书名/作者/语言、manifest(href→id/media-type)、spine 顺序 | 相对路径以 OPF 所在目录为基准 |
| `EpubToc` | `toc.ncx`（EPUB2）/ `nav.xhtml`（EPUB3）→ 章节；缺失时用 `<h1..h3>` 或 `TxtToc` 正则兜底 | 与 `TxtToc.Entry` 同构 |
| `XhtmlText` | XHTML → 纯文本（块级换行、实体表、去 script/style、编码判定） | 事件式状态机，不容错失败 |
| `EpubBook` | 门面：`open(path)`、`chapterCount()`、`chapterText(i)`、`titleOf(i)`、`globalOffsetOf(i)` | 按需加载，不整本驻留 |
| `CbzBook` | CBZ：列图片条目 → 按页解码 | 复用 `EpubZip` |
| 阅读器接入 | `TextReaderActivity` 增加"数据源"抽象：TXT 直接读、EPUB/CBZ 走 `EpubBook`/`CbzBook` | 分页/按键/进度/菜单层不动 |

### 5.2 位置模型（最重要的设计决定）

- 现有：`reader_config.json → books[path].offset` = 全书字符偏移；`BookState` 也有 offset 列。
- EPUB：推荐**"全局偏移 = 章起始偏移表 + 章内偏移"**，对上层继续暴露"单一 int 偏移"：
  - `chapterStarts[i]`：第 i 章在拼合文本中的起始偏移（可增量构建，只对已解析的章算）
  - 章内偏移 → 全局 = `chapterStarts[i] + off`
  - 全局 → 章内 = 二分 `chapterStarts` 再相减
- 这样 `pageStarts`、`ensureLayout`、`repaginate`、`BookState.update`、目录跳转**全部不用改语义**；代价是拼合文本需要"按需拼接"（例如 `chapterText(i)` 只返回当前章，但偏移锚定在全局坐标系）。
- **不建议**一次性 `StringBuilder` 拼整本：100 万字的书在 512MB 级设备上风险高；也不建议把 offset 改成"章号+章内偏移"（会牵动配置/进度/侧车文件的兼容）。

### 5.3 集成点（低成本）

- 书库 `BookStore`：允许 `.epub` / `.cbz` 扩展名入架；`EbookMeta`/`MetaCache` 可先从 EPUB 的 OPF 取书名作者（无则回退文件名）。
- 目录：EPUB 走 `EpubToc`（自带真实目录），TXT 仍走 `TxtToc` 正则；两者产出同一个 `TxtToc.Entry` 列表类型即可复用目录页 UI。
- 缓存：可仿 `.toc` 侧车文件，把"EPUB 解析结果（章节偏移/标题）"缓存成 `<书>.epub.toc`，头行同样写 `size/mtime` 校验 + 规则版本；**永不修改原书**。
- 构建：`build.bat` 的 `javac -source 1.6 -target 1.6 -bootclasspath android.jar` 无需改动；**不新增任何 jar**（`java.util.zip`、`org.xmlpull.v1` 都在 `android.jar` 里）。

### 5.4 CBZ 步骤

1. `EpubZip` 列条目，过滤 `.jpg/.jpeg/.png/.webp/.gif`，按文件名自然序（注意 `1.jpg, 10.jpg, 2.jpg` 的数值排序）。
2. `BitmapFactory.Options.inJustDecodeBounds=true` 先读尺寸 → 计算 `inSampleSize` 使长边 ≈ 屏幕长边 → 再解码；必要时 `inPreferredConfig = RGB_565` 省内存。
3. 一屏一图，翻页按键复用现有 `nextPage/prevPage` 语义；`RefreshController` 对图片页用更短的全刷间隔。
4. 进度：存"图片序号 + 文件名"，别存字符偏移（CBZ 没有字符坐标）。

---

## 六、风险与必须验证的点（按优先级）

| 编号 | 验证项 | 方法（只读、不碰设备状态；需 adb 时由主线统一执行） | 失败后果 / 备选 |
|---|---|---|---|
| A1 | 设备上 `java.util.zip.ZipFile` + `org.xmlpull.v1.XmlPullParser` 可用 | 在 ElderHome 里加一个隐藏的"EPUB 自检"页：打开 `/sdcard/Books/测试.epub`，显示 container/OPF/spine 条目数 | 失败则路线 A 直接死亡（但这是平台 API，风险极低） |
| A2 | 章节文本切分与偏移换算正确 | 用一本已知章节数的中文 EPUB：目录条数 vs 实际 `<h1>` 数；跳章后页码/状态栏是否落在章首 | 偏移算错会导致"改字号后页首漂移"（本机已有同类坑） |
| A3 | 图片解码内存上限 | CBZ 放一张 2000×3000 JPG，看 `BitmapFactory` 是否会 OOM；记录可承受的最大像素 | 需强制降采样或分块显示 |
| A4 | **仅路线 C**：WebView 按键可达性 + 刷新观感 | 起一个最小 WebView 页，注入 `DPAD_DOWN`/`PAGE_DOWN`，看焦点是否被 WebView 吃掉、是否残影 | 若被吃掉 → C 路线需改"自绘 + JS 桥"，成本再上一个台阶 |
| A5 | 脏书兼容面 | 准备 5–8 本真实 EPUB：EPUB2/EPUB3、含 nav、无 NCX、单文件、50MB 图册、UTF-8+GBK、章节名超长 | 决定容错代码量（估 1–1.5 天） |
| A6 | License 与依赖面 | 确认最终**不引入任何第三方 jar**；若引库则先确认 License + dx 兼容 | 无 License 文件（epublib）不能进产品 |

**已知的、不随路线改变的坑**：
- 电子纸只画白底黑字 + 粗黑焦点框，禁动画/透明/滚动（现有约定）→ EPUB 的"插图版式"只能退化为"整页位图"。
- EPUB 的目录跳转要求"章内定位"：`href="chapter3.xhtml#p12"` 的 fragment 至少要能定位到章首（fragment 精确定位可后置）。
- 不要动 `/sys/class/graphics/fb0/blank`；刷新只走现有 `RefreshController`。

---

## 七、推荐落点（一句话交付）

**走 A**：新增 `EpubZip/EpubContainer/EpubPackage/EpubToc/XhtmlText/EpubBook(+CbzBook)` 六个纯 Java 类（只用 `android.jar` 里的 `java.util.zip` + `org.xmlpull.v1` + `android.graphics.BitmapFactory`），对上层继续暴露"拼合文本 + 全局字符偏移 + `TxtToc.Entry` 目录"，分页/按键/进度/菜单层零改动；先跑 A1/A2/A3 三项验证，再进 P8 的"插图与版式增强"。

### 本次调研的取证清单（可复核）

- GitHub 提交时间：`https://github.com/<owner>/<repo>/commits/<branch>.atom`（2026-09-30 拉取）
- 构建/版本事实：`readium/kotlin-toolkit@develop:gradle.properties`（minSdk=24 / compileSdk=37 / 3.4.0）、`koreader/android-luajit-launcher@master:build.gradle`（minSdk=18）、`buggins/coolreader@master:android/app/build.gradle`（minSdkVersion 4）、`geometer/FBReaderJ@master:AndroidManifest.xml`（min 5 / max 10）、`myj365/epub4j@master:pom.xml`（Java 17）
- License 证据：`documentnode/epub4j` Apache-2.0、`grimmory-tools/epub4j` AGPL-3.0、`koreader/koreader` AGPL-3.0、`gezimos/inkos` GPL-3.0（均为 LICENSE 文件首几行直读）；`psiegman/epublib`、`kuaner/inkBoard`、`buggins/coolreader`、`geometer/FBReaderJ`、`FolioReader/FolioReader-Android` 的根目录未直读到 LICENSE/COPYING（探测 404）→ 对应条目标"未核实"
- 交互与刷新做法：`koreader/koreader@master:frontend/apps/reader/modules/readerpaging.lua`（`key_events.GotoNextPage/GotoPrevPage/GotoPosRel/GotoPercent`）、`frontend/device/kindle/device.lua`（`event_map[65]="RPgFwd"` 等）、`frontend/device/android/device.lua`（`hasEinkScreen`/`hasKeys`）、`buggins/coolreader@master:android/src/org/coolreader/crengine/EinkScreen.java`（`EinkUpdateMode{Clear,Fast,Active,A2}`）与 `ReaderView.java`（`onKeyDown` 键码分支）
- Android 4.4 WebView 版本：https://www.quirksmode.org/blog/archives/2015/02/android_webview.html （4.4 = Chromium 30，4.4.3 = Chromium 33）

---

*本文档为 P7 前置调研，未改动 `D:\jdread\ElderHome\` 下任何文件，未执行 adb 命令，未接触设备。*
