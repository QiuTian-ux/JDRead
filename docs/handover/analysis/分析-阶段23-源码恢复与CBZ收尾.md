# 阶段 23 · 事故与恢复：源码被截断 + CFR 反编译救回；CBZ 收尾

日期：2026-09-30
工程：`D:\jdread\ElderHome`（versionCode 13 / versionName 6.2）
真机：JDRead（Android 4.4.2 / API19）

---

## 一、事故：`TextReaderActivity.java` 被截成 0 字节

**经过**：我要给 CBZ 补两处收尾（画册读完页文案、图片页全刷间隔），照例写了个 Python 批量替换脚本。
脚本最后一行是：

```python
io.open(p, "w", encoding="utf-8", newline="\\n").write(s)   # 多写了一层转义
```

Python 把 `newline="\\n"` 当成两字符的非法换行符 → `io.open()` **在返回文件对象前就抛异常**，
但 `"w"` 模式**已经完成了截断** → `TextReaderActivity.java` 变成 0 字节（1616 行源码全没）。
更坑的是：脚本里三处替换都打印了 `ok`，只有最后写回失败 —— 一眼看去像是"改成功了"。

**为什么没有 git 兜底**：这个工程从头到尾没有版本控制（只在 2026-09-28 手工打过一次项目快照，
那份 `TextReaderActivity.java` 还是 v5.4 时代的 15 KB 版本，救不了 P1–P7 的全部改动）。

## 二、恢复：反编译最后一次成功构建的字节码

关键观察：**`ElderHome\obj\` 里留着 13:07 那次成功构建的全部 `.class`**（含 P7 全部功能），
所以"源码丢了"其实只丢了**注释和局部变量名**，逻辑还在字节码里。

本机现成的工具链（不用联网）：

```
D:\JDRead\tools\jdk8\jdk\bin\java.exe          # JDK8 的 java
D:\JDRead\tools\jdk17\jdk\bin\java.exe         # jadx 1.5.6 需要 Java 11+
D:\JDRead\tools\jadx\lib\jadx-1.5.6-all.jar    # jadx（这次太慢，跑了几分钟没出结果，弃用）
```

CFR 是当场从 Maven Central 下的（2.1 MB，IWR 可用，curl 那次静默失败）：

```
java -jar cfr.jar D:\jdread\ElderHome\obj\com\jdread\elderhome\TextReaderActivity.class \
     --extraclasspath "D:\jdread\ElderHome\obj;D:\jdread\tools\sdk\platforms\android-19\android.jar;D:\jdread\tools\libs\zxing-core-3.3.0.jar" \
     --outputdir D:\jdread\device-tmp\cfr-out2
```

结果：**63,777 字节 / 1,539 行的完整源码**（匿名内部类被 CFR 内联回原方法里，结构对得上）。

### 三处必须人工修的反编译瑕疵

| 症状 | 原因 | 修法 |
| --- | --- | --- |
| `LinearLayout` 被赋给 `EpubBook` 变量、编译报类型错 | 局部变量槽复用（无 `LocalVariableTable`，CFR 把两个变量当同一个） | 给 LinearLayout 局部重新起名 `root`，把该区域的引用改回去 |
| `eb == null` 但 `eb` 没声明 | 同上（原 `EpubBook` 局部被 CFR 提成了赋值给未声明变量） | 改成 `EpubBook eb = EpubBook.open(path);` |
| `float f;` + `float f2 = ... (f = ...)`、`可能尚未初始化变量 f` | 三元表达式里带赋值，CFR 拆错 | 改写成普通三元：`float f = n8 <= 1 ? 1.35f : (n8 == 2 ? 1.18f : 1.0f);` |

另外把 CFR 转义的 `\uXXXX` 全部还原成中文、把类注释换回项目自己的（含"分页纪律"那段硬约定），
并在类注释里标注**本文件由 CFR 反编译恢复**。

### 恢复后的验证（真机）

| 检查 | 结果 |
| --- | --- |
| 构建 | `BUILD_OK`（修完 3 处瑕疵后一次通过） |
| TXT（novel-test.txt） | 正文页排版正常：三级标题居中加粗、首行缩进、段间距都在 |
| EPUB（《巨人的陨落》体验版） | 开书回到上次位置（33%）、`第 152 页 · 共 154 页 · 目录 17 条 · 字号 40` |
| CBZ（test.cbz） | 图片页正常显示、翻页正常 |
| ANR / FATAL | `logcat` 计数 **0** |

## 三、防线：从今天起有源码快照

新增 `D:\jdread\snapshot-src.ps1`：把 `src\` + `AndroidManifest.xml` + `build.bat` + `res\` 复制到
`D:\jdread\backups\src-<时间戳>\`，同时维护一份 `src-latest`，只保留最近 12 份。
**改代码前后各跑一次**（本轮已生成 `src-20260930-132510`）。
反编译出的参考版本也留了档：`D:\jdread\backups\TextReaderActivity.cfr-recovered.java`。

## 四、CBZ 收尾（本轮的实际功能改动）

1. **画册读完页文案**：以前复用小说的结语，会说"这本书约 0 字，共 4 卷 0 章"（把 4 张图当 4 卷）。
   现在 CBZ 走 `buildCbzBlurb()`：真机显示
   「这本画册共 **4** 页，已经全部看完。从「page1.png」一直到「page10.jpg」。总共也没几页，随手就能再翻一遍。
   本次阅读用了 1 分钟。看完时间：2026-09-30 13:25。」（截图 `r7-cbz-blurb-2.png`）
2. **图片页全刷间隔**：`RefreshController.onPageTurn(act, overrideEvery)`，CBZ 模式下传 1
   ——**只在「自动重绘」打开时生效**（默认关），关了照旧不刷屏。图片残影比文字重，翻一页就该整屏重画。

## 五、教训（写进项目记忆）

1. **批量改代码的脚本，写回文件必须"先写临时文件再改名"**（`tmp` → `os.replace`），
   绝不要 `open(path,"w")` 直接覆盖；`newline` 这类参数错误也会先截断再报错。
2. **改完必须验证产物**：看源码片段、跑构建、看真机行为 —— 不能只看脚本打印的 `ok`。
3. **没有版本控制的长项目，每轮至少快照一次源码**（本轮已补上脚本）。真出事时，
   `obj\*.class` + 反编译器就是最后一道防线 —— 所以**别随手清 `obj\`**。
