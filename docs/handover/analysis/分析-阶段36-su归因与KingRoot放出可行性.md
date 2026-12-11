# 阶段36 · "把 KingRoot 放出来换 root"的可行性调查（结论：死锁，但有明确的可行路线）

> 时间：2026-09-30 23:47 – 00:15
> 起因：用户提议"有必要可以先把 KingRoot 放出来，调试完再 ban"
> 结论：**提议方向对（卡点确实是授权 App 起不来），但在不重启/不进 recovery 的前提下走不通** —— 存在一条硬死锁；
> 同时**纠正了 `02-踩坑与责任人.md` A4 的一个错误结论**（能省下一轮几小时）。

---

## 一、先把"真正的拆弹机制"搞清楚（交接文档之前只记了一半）

`02` 的 A3 只写了"`Kinguser.apk` 被 chmod 000 + chattr +i"。实际去读 `/system/etc/install-recovery.sh`，
里面躺着三段**开机自动执行**的清场代码（75s / 200s / 400s 各一次，**每次重启都会重跑**）：

```sh
# kingroot-battery-net (2026-09-30)
(sleep 75
 CLASSPATH=/system/framework/am.jar app_process /system/bin com.android.commands.am.Am force-stop com.kingroot.kinguser
 busybox pkill -x kr_guard
 busybox pkill -f 'com.kingroot.kinguser'
 chmod 000 /data/data/com.kingroot.kinguser/applib/ktools
 busybox pkill -f ktools) &

# kingroot-battery-net-v2 (2026-09-30)
(sleep 200
 ... am force-stop ...
 pm disable-user com.kingroot.kinguser
 chmod 000 /data/data/com.kingroot.kinguser/applib/{kd,ktools,iscan,krdem,tools,tm.dex}
 sleep 200 ... (再清一遍)) &
```

外加 `/system/app/Kinguser.apk` 被 `chmod 000`（`---------- root root`）。
**这三处合起来才是"su 断"的真正原因**：授权用的大管家 App 被禁 + 它的私有二进制被锁权限。

> 顺带发现：这段脚本是**以 root 身份**在开机时执行的 —— 这就是为什么"没有 root"也能改 `/data` 下的属主文件。

---

## 二、为什么"放出来"走不通：一条硬死锁

我按用户思路去做，实测走到哪儿：

| 步骤 | 实测结果 |
| --- | --- |
| ① 看包状态 | `pm list packages \| grep -i king` → **空**。因为 system apk 权限 000，**PackageManager 开机扫不到它**，这个包在当前系统里**等于没安装** |
| ② 那直接装一个到 /data 呢（不需要 root，绕开 /system） | 本地备份的 `Kinguser.apk` 与设备上 system apk **字节数完全一致（13,232,672）**，是原件、签名没问题；但也因此**撞 UID 冲突**：<br>`Failure [INSTALL_FAILED_UID_CHANGED]` |
| ③ 死锁点 | `/data/data/com.kingroot.kinguser` **还在**（属主 `u0_a3`=10003），而新安装会被分到新的 app id（本项目 ElderHome 是 10019）→ 数据目录属主不匹配 → 拒装。**要删这个目录又必须 root** |
| ④ 绕开 App 直接拿 root？ | 不行，见第三节 |

**因果链（闭环）**：
`要 root` → `su` 需要 KingUser 授权 App → App 装不上 → 因为残留数据目录属主不匹配 → 删它需要 root → 回到起点。

---

## 三、`ku.sud` 侧也确认了"无旁路"（这次的硬证据）

`su` 只是软链：`/system/bin/su -> /system/xbin/ku.sud`，而 `ku.sud` 是 **setuid root 且正在运行**（两个 root 进程）。
把 217,964 字节的 `ku.sud` 拉到 PC 提取字符串后得到它的授权机制：

```text
/data/local/tmp/krperm.txt                                   ← 见第四节（不是授权文件！）
/data/data/com.kingroot.kinguser/files/kinguser.cfg
/dev/kinguser.req.cache/.socketXXXXXX                        ← 授权结果通过这个 socket 回传
/system/bin/am start -n com.kingroot.kinguser/com.kingroot.kinguser.activitys.SuNotifyActivity
/system/bin/am broadcast -a '%s' --ei caller_uid '%d' --ei desired_uid '%d' --es desired_cmd '%s' --es socket '%s' ...
Usage#2: su uid COMMAND...                                   ← 第二种用法（内部用）
```

也就是说：**每次 su 都会去拉起 KingUser 的 `SuNotifyActivity` 让人点"允许"**，然后用 socket 收结果。
App 不在 → 超时。我按它的 `Usage#2` 试了四种调用形式，**全部挂住等授权，无一例外**：

| 调用 | 结果 |
| --- | --- |
| `su 0 id` | 挂住 8s → 超时 |
| `su 0 -c id` | 挂住 8s → 超时 |
| `su root id` | 挂住 8s → 超时 |
| 裸 `su` | 挂住 8s → 超时 |

→ **没有 uid 白名单、没有环境变量旁路、`su uid cmd` 也照样要授权。**

> ⚠️ 副作用提醒：跑 `su` 会让 `ku.sud` 反复重试拉起 `SuNotifyActivity`（实测约 20 次 / 4 分钟，之后自己停）。
> 本次已在日志里核实**已停止、没有持续耗电**；重启也能清掉。以后在真机上试 su 请知悉这一点。

---

## 四、❗纠正 A4 的一个错误结论（这条能省下一轮几小时）

`02` 的 A4 写："唯一有希望的路径 = capstone 反汇编 `ku.sud` 挖 `krperm.txt` 格式（常量线索 `100001`）"。

**实测：`krperm.txt` 根本不是授权文件。** 设备上现存那份（87 字节）内容是：

```
[et] [   4 <--] Onyx
[et] [   6 <--] JDRead
[et] [  11 <--] armeabi-v7a
[krdem] v1021
```

这是 **`krdem`（KingRoot 的设备信息上报组件）写下的设备指纹缓存**（厂商/型号/ABI），
`ku.sud` 只是顺手读它。所以当初"试五种 krperm.txt 内容 + 重启"**从原理上就不可能成功**——
往一个设备信息缓存里写授权规则，读的人压根不按这个判。

**因此下面这些路以后不要再走了**（都已证实无效）：

1. 重装 KingUser v197（改过 manifest → 签名必破）→ 且当前真正拦路的是 `UID_CHANGED`，不是签名
2. `krperm.txt` 各种格式 + 重启
3. 厂商 `push_to_system` 通道（`ctl.start` 在 4.4 不支持传参）
4. `pm unblock` / `pm enable` —— **包根本不在 PackageManager 列表里，没东西可以 enable**
5. `chmod`/`chattr` 回滚 `/system/app/Kinguser.apk` —— 需要 root，死锁

---

## 五、还剩哪些真正可行的路线（按风险排序）

| 路线 | 做法 | 风险/代价 |
| --- | --- | --- |
| **A. 进 recovery（若有 root adb）** | recovery 里删掉 `/data/data/com.kingroot.kinguser` → 重启 → `pm install` Kinguser.apk（本地备份原件）→ 拉起它用**五键**点"允许"→ su 通 → 顺手把 `install-recovery.sh` 里那两段清场删掉，root 就稳了 | **需要重启进 recovery**；若 recovery 没有 adb 则白跑一次（可重启回来）。**这条最有可能一次成功** |
| **B. 反汇编找旁路** | 用 capstone 把 `ku.sud` 的授权判定反出来，看有没有"特定 uid/特定文件即放行"的分支 | 纯软件、不用重启；但要花时间，且**已证实四种调用形式都不放行**，期望值不高 |
| **C. 不恢复 root（推荐先这样）** | 继续打磨阅读体验；需要 root 的三件事都有免 root 替代：`preBooksConfig` 只是书库里多一本书（外观）、keylayout 的 A 键已在应用层兜底（`KeyRouter` 把 `CTRL_LEFT` 当 `LEFT`）、`su -c` 拉起未导出 Activity 只是调试方便 | 零风险 |

> **建议**：先按 C 继续推进阅读质感（那是当前主线）；等你哪天想彻底解决，再一起走 A（那需要你同意重启一次）。

---

## 六、本次操作对设备的净影响：**已全部还原**

| 项目 | 状态 |
| --- | --- |
| king 相关包数量 | 0（与操作前一致） |
| `/data/app` 残留 | 无（安装失败未落盘） |
| 我推上去的测试文件（`/sdcard/Kinguser.apk`、`/data/local/tmp/sutest.*`、`/sdcard/shots/cur*.png`） | 已删除 |
| `ku.sud` 重试循环 | 已自行停止（日志核实） |
| ElderHome | 正常运行（`TextReaderActivity` 前台，`lastUpdateTime=23:34`） |
| 回滚基线（记录在案） | 操作前：0 个 king 包 / su 挂住；若将来装了 KingUser，回滚 = `pm uninstall com.kingroot.kinguser` + 重启（重启会自动重跑拆弹脚本，等于自动 re-ban） |
