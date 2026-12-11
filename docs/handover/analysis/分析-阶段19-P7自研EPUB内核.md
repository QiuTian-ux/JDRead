# 阶段 19 · P7 第一步：自研 EPUB 内核跑通（真机已验证）

日期：2026-09-30
工程：`D:\jdread\ElderHome`，versionCode 13 / versionName 6.2
真机：JDRead（Android 4.4.2 / API19，1072×1448）
路线：**自写 `java.util.zip` + `XmlPullParser`，不引任何第三方 jar**（依据 `分析-P7-EPUB参考与选型.md`）

---

## 1. 新增的六个类（全部纯 Java，只用 android.jar）

| 类 | 职责 | 关键实现 |
| --- | --- | --- |
| `EpubZip` | ZIP 内核（EPUB/CBZ 共用） | `ZipFile` + `getEntry()` 随机访问；条目名先精确匹配、再忽略大小写、再后缀匹配；文本先 UTF-8 解，出现替换字符退 GB18030；`resolve()` 处理相对路径与 `../`、URL 解码、丢掉 `#片段` |
| `EpubPackage` | `META-INF/container.xml` → OPF；OPF → 书名/作者/manifest/spine/ncx/nav | 先 `XmlPullParser`（事件式），解析不动退标签级正则（`attr()`/`attrOfFirstTag()`）；spine 为空的坏包直接放弃解析、走兜底 |
| `XhtmlText` | XHTML → 纯文本 | 块级标签（p/div/br/h1-6/li/tr/section…）当换行、`script/style/head/svg` 连内容丢掉、其余标签删除、自建命名实体表 + 数字实体、空白规整 |
| `EpubToc` | 目录：EPUB3 `nav.xhtml` → EPUB2 `toc.ncx` → 正文标题兜底 | nav 按 `<ol>` 嵌套深度定层级；ncx 按 `<navPoint>` 深度 + `<text>`/`<content src>`；href → 章索引 → 全局偏移；产出与 TXT 同构的 `TxtToc.Entry` |
| `EpubBook` | 门面：`open(path)` → 书名/作者/拼合正文/目录 | 按 spine 顺序抽章节文本拼成一个 String（上限 400 万字符，超了置 `truncated`）；OPF 没 spine 时按包内 xhtml 自然序兜底（chapter2 排在 chapter10 前） |
| `TxtToc.scan(text)`（新增） | TXT 与 EPUB 兜底共用同一套标题识别 | 把原来 `parse()` 的按行循环抽出来复用 |

阅读器接入只改了两处：
1. `TextReaderActivity.onCreate`：`.epub` 走 `EpubBook`（正文+目录一次拿齐），其它仍走 `TxtText`/`TxtToc`；
2. `HomeActivity.openInReader`：允许 `.txt/.epub/.cbz` 都由自研阅读器打开（书架/文件页都走它）。

**分页、按键、进度、菜单、目录页、Ui 规范一行都没改** —— 这正是选路线 A 的目的（对上层仍只暴露「拼合文本 + 全局字符偏移 + 目录」）。

## 2. 真机验证（A1/A2/A5）

| 断言 | 证据 | 结果 |
| --- | --- | --- |
| **A1** 设备上 ZipFile + XmlPullParser 可用 | 打开 `/sdcard/Books/dsh-test.epub`（EPUB2：mimetype + container.xml + OEBPS/content.opf + toc.ncx + chapter1.xhtml）→ `p7-02-epub-portrait.png`：标题栏「JDRead 测试书 0%」（OPF 的 dc:title）、正文「第一章 测试」+ 两段正文 | ✅ |
| **A2** 章节文本切分与偏移换算 | 同页状态栏「第 1 页 · 共 1 页 · **目录 1 条**」；按 W（DPAD_UP）→ 目录页 `p7-03-epub-toc.png`：面包屑「JDRead 测试书 › 目录」、条目「第一章 测试」，层级/偏移都对 | ✅ |
| **A5** 真实书兼容（商业 EPUB3） | 打开 `/system/media/prebooks/30347354.epub`（《巨人的陨落》体验版，494 KB）→ `p7-04-real-epub.png`：标题栏「《巨人的陨落》体验版 0%」、正文「第一章 / 1911年6月22日 / …」排版正常、状态栏「第 1 页 · 共 2 页 · 封面 · **目录 17 条**」 | ✅ |
| 排版一致性 | EPUB 页面与 TXT 页面同样走 StaticLayout：标题居中加粗、首行缩进、段间距、页边距都一致（对比 `p6-06-final-reader.png`） | ✅ |

> 附带发现（顺手修的）：之前测试乱按键把阅读设置改乱了（加粗开、缩进关、对比度淡、字号 42、横屏），本轮已恢复成迁移时的默认：字号 40 / 行距 1.15 / 段间距 0.6 / 缩进开 / 平滑开 / 对比度正常 / 每 20 页 / 提示 1200ms / 竖屏 / 前光 2。

## 3. 已知取舍与下一步

**本步的取舍**（与调研结论一致）：
- 只取「文字 + 章节」，CSS/字体/插图不还原 → 版式丢失是设计取舍；
- 整本拼成一个 String（上限 400 万字符）；**还没做按章懒加载**，超长书会截断并提示；
- 目录的 `#片段` 只定位到章首，不精确到章内锚点；
- 还没有把解析结果缓存成侧车文件（每次开书都要重新解包 + 抽文本，真实书首开约 1–2 秒）。

**下一步（P7 收尾）**：
1. `CbzBook`：列图片条目 + 自然序 + `BitmapFactory` 降采样一屏一图（复用 `EpubZip`；**A3 图片内存上限要在设备上实测**）；
2. 侧车缓存 `<书>.epub.toc`（存书名/作者/章节偏移/目录，头行带 size/mtime + 规则版本），把开书时间压到 100ms 级；
3. 按章懒加载 + 全局偏移表，替掉"整本 String"（对付百万字大书）；
4. **自建书架**：扫 `/sdcard/Books`（+ `/system/media/prebooks`）自己建索引，去掉对 `/sdcard/.gdos/books.db`（京东快照）的依赖，并把 `RootCmd.openBook()` 这条开书入口拆掉；
5. 真机回归：11 场景按键矩阵 + 目录跳转 + 位置持久化（TXT 与 EPUB 各跑一遍）。
