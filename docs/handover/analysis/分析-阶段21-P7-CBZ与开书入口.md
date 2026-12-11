# 阶段 21 · P7 第三步：CBZ 图片漫画 + 拆掉 RootCmd 开书入口

日期：2026-09-30
工程：`D:\jdread\ElderHome`，versionCode 13 / versionName 6.2
真机：JDRead（Android 4.4.2 / API19，1072×1448 灰阶墨水屏）

---

## 1. CbzBook：图片漫画内核（复用 EpubZip）

| 关注点 | 做法 |
| --- | --- |
| 列页 | `EpubZip.names()` 过滤 `.jpg/.jpeg/.png/.webp/.bmp`，**自然序**排序（`page2` 在 `page10` 前），`comicinfo.xml` 这类非图片条目自动忽略 |
| 内存纪律 | ① 解码前先 `inJustDecodeBounds` 只读尺寸；② 按屏幕长边算 `inSampleSize`（2 的幂，上限 16）；③ `inPreferredConfig = RGB_565`（墨水屏本来灰阶，省一半内存）；④ **一次只驻留一页位图**，翻页先 `recycle()` 上一页，退出 `onDestroy` 关 zip |
| 解码入口 | `EpubZip.stream(name)`（新增，直接给 ZipInputStream，不把压缩数据整块读进内存） |

**阅读器接入**（`TextReaderActivity` 加一个 `cbzMode` 分支，其余全复用）：

- 位置语义：CBZ 没有字符坐标 → **用「图片序号」当偏移**（`cfg.offset` / `BookState` / 百分比都照旧走）；
- 翻页：`nextPage/prevPage` 改成序号 ±1，末页再翻 → 读完页；
- 目录：`toc` = 图片清单（`TxtToc.Entry`，offset=序号），目录页跳转直接跳图；
- 状态栏：`第 N / M 页 · 图片 pageX.jpg · A/D 翻页 · S 菜单`；
- 绘制：`drawCbzPage()` 等比缩放居中；`ensureLayout/repaginate` 在 CBZ 下不建 StaticLayout；
- `onDestroy` 释放位图与 zip 句柄。

## 2. 真机验证

测试用 CBZ：本地用 Python 造 `test.cbz`（1.48 MB，4 页 + 一个 `comicinfo.xml` 干扰项）：
`page1.png`（1072×1448 灰阶）/ `page2.jpg`（643×800）/ `page10.jpg`（**2400×3200，775 KB 的大图**）/ `page3.jpg`（720×1008）。
命名故意混入 `page10`，用来验证自然序；大图用来验证 A3（图片内存上限）。

| 断言 | 证据 | 结果 |
| --- | --- | --- |
| CBZ 打开进图片模式 | `p7-10-cbz-page1.png`：标题栏 `test.cbz 0%`、状态栏 `第 1 / 4 页 · 图片 page1.png` | ✅ |
| 翻页换图 + 百分比 | `p7-11-cbz-page2.png`：`50%`、`第 2 / 4 页 · 图片 page2.jpg`，封面图等比缩放居中 | ✅ |
| **A3 大图内存** | `p7-13-cbz-page4.png`：`100%`、`第 4 / 4 页 · 图片 page10.jpg`（2400×3200 原图，靠 inSampleSize 降到屏幕尺寸）；`logcat` 无 `OutOfMemory` | ✅ |
| 自然序 | 第 4 页是 `page10.jpg`（按字典序它该排第 2）→ 自然序生效 | ✅ |
| 非图片条目被忽略 | 页数 `4`（不是 5），`comicinfo.xml` 没被当成页 | ✅ |
| 位置持久化 | 重装 APK 后再开同一本，仍停在第 4 页（`p7-14-cbz-after.png` 字节数与 p7-13 完全一致） | ✅ |
| 开书速度 | `Displayed com.jdread.elderhome/.TextReaderActivity: +986ms` | ✅ |

## 3. 拆掉 RootCmd 开书入口（P7 目标项）

- `RootCmd.openBook()` **删除**（以前写 `open:<路径>` 让 root 助手交给京东阅读打开）；
- 书库 / 文件页遇到读不了的格式（pdf/mobi/azw3/azw/chm/fb2）→ 不再转交别的 App，直接说清楚：

  **`暂时打不开 .pdf 格式：test.pdf（支持 TXT / EPUB / CBZ）`**（真机 `p7-18-pdf-msg.png`，在 `/sdcard/Books` 里选 `test.pdf` 触发）

- `RootCmd` 保留 `available()`（首页那句"助手就绪"）与 `settings:/wifi:` 两个协议方法，类注释写明 `open:` 已停用；
- 全仓 grep 复核：`RootCmd.` 只剩 `available()` 一处调用。

> 取舍说明：这意味着 PDF/MOBI/AZW3/CHM 在自研阅读器里暂时读不了（设备上本来也没有这类文件，`/sdcard/Books` 里只有 TXT/EPUB/CBZ）。
> 要恢复"转交其它 App 打开"只需把 `openBook` 写回 `RootCmd` 并改回调用点。

## 4. P7 完成度盘点

| P7 目标 | 状态 |
| --- | --- |
| 自研 EPUB ReaderCore | ✅ 六个类 + 真机（小样本 / 真实商业书 / 缓存） |
| 自研 CBZ ReaderCore | ✅ `CbzBook` + 阅读器图片模式 + 真机（含大图内存验证） |
| 自建书架 | ✅ `Shelf`（/sdcard/Books + 预置书目录），`BookStore` 已删 |
| 拆掉 books.db 依赖 | ✅ 不再读 `/sdcard/.gdos/books.db` |
| 拆掉 RootCmd 开书入口 | ✅ `openBook` 已删，读不了的格式老实说 |

**剩下的（不影响"能用自研阅读器读三种格式"，属增强项）**：
1. 按章懒加载（现在整本 String，上限 400 万字符）；
2. 目录 `#片段` 精确定位到章内锚点；
3. CBZ 的"图片页全刷间隔"比正文更短（图片残影更明显）——待实测残影后定值；
4. TXT / EPUB / CBZ 三种格式各跑一遍 11 场景按键回归矩阵（P7 收尾回归）。

## 5. 本轮踩的坑

- **补丁脚本中途 `sys.exit(1)` 导致前 12 处替换全部丢失**：脚本是"全部替换完再写文件"，最后一步没匹配到就直接退出，文件没写回；
  表现是"脚本说 ok、构建也成功、但设备上跑的是旧逻辑"（第一次开 CBZ 时被当 TXT 渲染出乱码）。
  **教训**：批量改代码的脚本要么最后必写（把"写回"放在 try/finally），要么每步单独落盘；改了代码后要用"看源码片段/看行为"复核，不能只看脚本输出。
- 设备闲置会自动息屏，`screencap` 得到全黑小图（9481 B）——注入按键前先 `input keyevent 224` 唤醒，必要时 `keyevent 82` 解锁。
