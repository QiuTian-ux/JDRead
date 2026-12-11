# 阶段 32 · ANR 事故复盘（字间距 span 把分页拖垮）

日期：2026-09-30 21:59–22:05
用户反馈：**"？？？不是未响应了我去啥原因"** —— 屏幕上真的弹着系统「应用无响应」对话框。

---

## 一、现场证据（照着这几条查的）

```powershell
adb shell "dumpsys window windows | grep mCurrentFocus"
#   → Window{... u0 Application Not Responding: com.jdread.elderhome}   ← 系统 ANR 对话框
adb shell "logcat -d -v time | busybox grep -E 'ANR in|Input dispatching'"
#   → 21:59:50 InputDispatcher: Application is not responding ... TextReaderActivity
#      It has been 5006.1ms since event
#   → 21:59:52 ActivityManager: ANR in com.jdread.elderhome
#      Reason: Input dispatching timed out
#      CPU: 82% / 94% com.jdread.elderhome（是自己在忙，不是死锁）
adb shell "logcat -d | busybox grep GC_"
#   → 每 ~2 秒一次 GC_CONCURRENT（freed ~550K）＝ 有循环在持续分配内存
```

处置：`input keyevent 23` 点掉对话框 → `am force-stop` + 重启桌面（阅读进度不丢）。

## 二、定位：加计时日志量出来的

在 `newPaint()`（字体）与 `buildLayout()`（分页）里打耗时日志，只打印 >25ms 的：

```
字体加载 苹方替代-思源黑体.ttf 用时 37ms（主线程=true）      ← 字体不是问题
分页慢：paint=38 slice=92 layout=1136 总=1266ms 字符=798 字间距=1 主线程=true   ← 真凶
分页慢：paint=1  slice=316 layout=1104 总=1421ms 字符=798 字间距=1 主线程=false
```

**一页 798 个汉字排版要 1.1–1.4 秒**（正常应该 30–40ms），主线程一分页就超过 5 秒无响应 → ANR。

## 三、根因：逐字符 `ReplacementSpan` 让 StaticLayout 走慢路径

P11 做"字间距"时，因为 Android 4.4 没有 `Paint.setLetterSpacing`（API21 才有），
我给**每个汉字**套了一个加宽的 `ReplacementSpan`（`LetterSpaceSpan`）。
功能是对的（字确实拉开了），但 `ReplacementSpan` 会让 `StaticLayout` 的测量走逐字慢路径 ——
一页 600 多个 span，每行还要回调 `getSize()` 做 `measureText()` → **慢约 30–50 倍**。

## 四、修法：等效但几乎零开销的做法

> **排版时把行宽收窄，绘制时再横向拉伸回原宽。**

- `layoutWidth(w) = w − letterSpace × (w / fontSize)`（每行少掉"字数×间距"的宽度）；
- 绘制时 `canvas.scale(w / layoutWidth, 1.0f)` 拉回原宽度；
- 视觉上就是字与字之间拉开了间距；字形只被横向拉伸 `letterSpace/fontSize`（1/46 ≈ 2%，肉眼不可见）；
- 开销 ≈ 0（没有 span、没有额外测量）。

代码：`TextReaderActivity.layoutWidth()` / `letterStretch()`；`LetterSpaceSpan` 已删除。

## 五、修后实测（同一本书、同样的设置）

| 指标 | 修前 | 修后 |
| --- | --- | --- |
| 每页排版耗时 | **1136–1421 ms** | **27–45 ms**（首屏 120ms） |
| ANR | 有（21:59:50） | **0** |
| 排版观感 | 行距 83px、字高 44px、字宽 42px、边距 6.2%×6.6%、15 段/页 | 一致 ✓（字间距还在 ✓） |
| 字体加载 | 37 ms | 16 ms（不是问题） |

真机截图：`D:\jdread\shots\perf-1-after.png`（字间距 + 高光灰带都正常）。

## 六、教训（已写进交接）

1. **API19 上"逐字符 ReplacementSpan"是性能陷阱**：首行缩进用它是无奈（每个段落才一个），
   但**绝不能按字符用**——StaticLayout 会走慢路径，慢几十倍。要"字间距"就用
   "收窄排版 + 拉伸绘制"这类等效变换。
2. **给分页/排版加"慢页看门狗"日志**（>25ms 才打印）——这次就是靠它一眼看出真凶；
   平时不占开销，下次再出 ANR 也能立刻定位。
3. **ANR 现场先看三样**：`mCurrentFocus`（是不是 ANR 对话框）、`logcat` 的 `ANR in` + `Reason` + CPU 占用、
   GC 频率（每 2 秒一次 GC = 有循环在分配）。
4. 用户报"未响应"时**第一件事是把对话框点掉、恢复可用**，再谈修复。
