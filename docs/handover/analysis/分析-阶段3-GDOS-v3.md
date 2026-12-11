# 阶段三 · GDOS v3 落地（可用的电纸书系统壳）

日期：2026-09-28　设备：JDRead（Android 4.4.2）　产物：`com.jdread.elderhome` v3.0（23 KB）

## 一、这一阶段做成了什么

**一条真正跑通的链路**（全部实机验证）：

```
按键/键盘 ──► GDOS 首页（自研，焦点导航）
                 │
                 ├─ 继续阅读 ──┐
                 ├─ 书库列表 ──┤ 写 /sdcard/.gdos/open.cmd
                 ├─ 设置/WiFi ─┤
                 └─ 传书/文件/前光（直接拉起对应应用）
                               │
                     root 助手 gdosd.sh（开机常驻）
                               │
                     am start -n com.onyx.jdread/.reader.ui.ReaderActivity
                          --es bookPath <路径> --es bookName <名>
                          --ei openSource 1 --ei openType 1
                               │
                     京东读书 · 原生阅读引擎（排版/字体/目录/书签/漫画/手写 全保留）
```

### 实测记录（每一条都有截图/日志）
| 动作 | 结果 |
| --- | --- |
| 首页「继续阅读」按确定 | gdosd 日志 `open /sdcard/Books/dsh-test.epub` → `mResumedActivity = ReaderActivity` ✅ |
| 「书库」列表方向键下移 2 行 + 确定 | gdosd 日志 `open /system/media/prebooks/30347354.epub` → 原生阅读器打开该书 ✅ |
| 「网络传书」按确定 | 状态行变为「传书已开 http://<本机IP>:8080」✅ |
| 「设置」「WiFi」按确定 | gdosd 代发 Intent（`onyx.intent.action.SETTINGS` / `android.intent.action.WIFI_ENABLE`）✅ |
| 焦点导航 | 首页 7 个入口、书库每本一行，全部粗黑框清晰可见 ✅ |
| 书库数据 | 状态行显示「系统助手就绪 · 书库快照正常 · 7 本」✅ |

截图：`D:\jdread\shots\v3_home.png`（首页）、`v5_b_row2.png`（书库焦点框）

## 二、系统组成（三件套）

### 1) 首页：`com.jdread.elderhome`（自研，23 KB）
- 入口：继续阅读（显示最近书名+进度）／书库／网络传书／文件／设置／WiFi／前光
- 电纸屏适配：纯白底、无动画、无透明；焦点=粗黑框；行高 72dp、字号 24–34sp
- 按键：方向键走焦点（显式 nextFocus 保证顺序），确定键进入，返回键在书库内返回首页、首页吞掉返回键
- 内置网络传书：HTTP 上传（:8080，存 `/sdcard/Books`，京东读书会自动扫描入库）

### 2) root 助手：`/system/etc/gdosd.sh`（开机由 install-recovery.sh 拉起）
- **书库快照**：每 ~15 秒把 `/data/data/com.onyx.jdread/databases/ContentDatabase.db` 复制到
  `/sdcard/.gdos/books.db`（普通 App 读不了原库，这是权限绕道）
- **命令通道**：监视 `/sdcard/.gdos/open.cmd`，支持
  `open:<书路径>` / `settings:` / `wifi:` / `home:`
- **状态回报**：把前台包名与电量写进 `/sdcard/.gdos/state.txt` 供首页显示
- 日志：`/data/local/tmp/gdosd.log`

### 3) 输入层（保留，作为辅助）
- `.kl` 映射：`Vendor_04e8_Product_7021.kl` 把蓝牙键盘 WASD → 方向键
- keybridge（按键→触摸注入）：用于京东读书**内部列表页**等不吃按键的界面
- 主路径已不依赖它：开书/设置/WiFi 都走 gdosd 命令通道

## 三、书库数据（我们只读、不写）

`/sdcard/.gdos/books.db` → `Metadata` 表关键字段：

| 字段 | 用途 |
| --- | --- |
| `nativeAbsolutePath` | 书文件路径（开书就用它） |
| `title` / `authors` | 书名/作者（本机多为 NULL，回落到文件名） |
| **`progress`** | 阅读进度（百分比字符串，如 `100.00%`） |
| **`lastAccess`** | 最近访问时间戳 → 「继续阅读」按它排序 |
| `type` / `size` / `hashTag` / `lastModified` | 其它元数据 |

设备自带 6 本预置书在 `/system/media/prebooks/*.epub`；用「网络传书」传进 `/sdcard/Books` 的书会被自动登记（实测 id=7）。

## 四、构建与更新

```bat
:: 改完代码一键构建（aapt → javac → dx → 打包 → zipalign → 签名）
D:\jdread\ElderHome\build.bat
:: 覆盖安装
adb install -r D:\jdread\ElderHome\out\elderhome-signed.apk
```
工具链：`D:\jdread\tools\jdk17`（jadx/apktool 用）、`D:\jdread\tools\jdk8`（dx 编译用）、
`D:\jdread\tools\sdk`（build-tools 19.1 + android.jar）

## 五、下一阶段（按价值排序）

1. **书名/作者**：快照保留 `title/authors`，若为空则从 EPUB 的 OPF 里读（自研轻量解析），列表显示真书名。
2. **传书页做成独立界面**：显示地址 + 二维码 + 已收文件列表（当前只靠状态行提示）。
3. **刷新策略**：按 CrossPoint 的做法，每 N 次翻页做一次全屏刷新消残影（keybridge 统计翻页数触发）。
4. **睡眠屏**：复用现有休眠，把封面/固定图作为睡眠屏。
5. **长按语义**：长按方向键=跳章、长按确定=书签（keybridge 侧实现）。
6. **文件模块自研**：现在是调 Root Explorer；后续做极简文件树（点书同样走 open.cmd）。
7. **阅读进度回写**：我们只读；若要做"我们在首页标记已读"，需解析 `progress` 并展示（已可用）。

---

## v3.1 更新（2026-09-28）：书库显示真书名

**问题**：京东读书数据库里 `Metadata.title/authors` 基本都是 NULL，列表只能显示文件名（30305487.epub 这种）。

**做法**：新增纯 Java 的 EPUB 元数据读取（`EbookMeta.java`）——
打开 zip → `META-INF/container.xml` 找 OPF → 解析 `dc:title` / `dc:creator`；
并用 `MetaCache.java` 把结果缓存到 `/sdcard/.gdos/meta.tsv`，避免每次重新解压。

**实测结果**（缓存文件原文，全部解析成功）：
```
/sdcard/Books/dsh-test.epub            JDRead 测试书              DSH
/system/media/prebooks/30305487.epub   不完美，才美Ⅱ：情绪决定命运   海蓝博士
/system/media/prebooks/30347354.epub   《巨人的陨落》体验版        （英）肯•福莱特（Ken Follett）
/system/media/prebooks/30391235.epub   赶集·集外                  老舍
/system/media/prebooks/30380098.epub   颠覆者：周鸿祎自传          周鸿祎，范海涛
/system/media/prebooks/30386510.epub   风筝怨                     余光中
/system/media/prebooks/30359996.epub   麦肯锡极简工作法            刘易斯
```
截图：`D:\jdread\shots\v6_a_library_titles.png`（书库列表已显示"书名 作者 [进度]"）

**改动文件**：`EbookMeta.java`（新增）、`MetaCache.java`（新增）、`BookStore.java`（书名回填）
