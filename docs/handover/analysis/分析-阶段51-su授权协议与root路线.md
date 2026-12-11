# 分析-阶段51 · su 授权协议解码 + root 路线重估（2026-10-01 18:30）

执行：DSH（DeepSeek）。用户给了 [cnblogs 的 JDRead1 破解教程](https://www.cnblogs.com/arbo/p/14619813.html) 问有没有启发。
结论：**启发有，但它不能直接破我们现在的死锁**；不过顺着它我**解码了 su 的授权协议**，这是之前 11 条通道都没做到的。

---

## 一、先回答"那篇文章有没有用"

那篇是 2021-04 的《让JDRead1走向开放》，流程是：
① PC 端 **KingRoot 3.5** 用 USB root（设备侧装 KingRoot）→ ② 「jdread1助手」替换 `services.jar` 破解安装限制 →
③ 用 `rmkingroot` 把 KingRoot 换成 SuperSU。

**对我们没用，原因**：
- 它整条链的前提是**设备侧 KingRoot App 正常**（能弹窗授权）。我们的 App 已经坏了、而且**装不回去**（见第三节）；
- 替换 `services.jar` / `rmkingroot` 都**需要先有 root**（鸡生蛋）；
- 它的 KingRoot 是 3.5（2015 代），我们 ROM 里的是 **2020-12-16 构建**的 KingRoot（`su --version` = **3.79:kinguser_su**），代际不同。

**但有两处收获**：① 确认这个设备本来是**厂商预置 root**（所以不需要漏洞，缺的只是那个 App）；② 找到社区工具（[RmKingroot](https://github.com/inX95/RmKingroot)、
[Replace_KingRoot_with_SuperSU](https://github.com/HemanthJabalpuri/Replace_KingRoot_with_SuperSU)），**等拿回 root 之后**用来把 KingRoot 换成干净的 SuperSU。

## 二、【新】su 的授权协议：全在二进制字符串里（`/system/xbin/ku.sud`，md5 C26651C1…）

```
/system/bin/am broadcast -a '%s' -f '%d' -f '%d'
    --ei caller_uid '%d' --ei desired_uid '%d' --es desired_cmd '%s'
    --es socket '%s' --ei version_code '%d' --ei cmd_type '%d' %s > /dev/null
-n com.kingroot.kinguser/com.kingroot.kinguser.receiver.SuRequestReceiver
/system/bin/am start -n com.kingroot.kinguser/com.kingroot.kinguser.activitys.SuNotifyActivity
应答值：ALLOW / SUPER_ALLOW / PRETENT_ALLOW / S_DENY
socket 名：com.kingroot.kinguser.su.379 / com.kingroot.kinguser.policy.monitor.379 / com.kingroot.kinguser.ku_server
其它：/data/local/tmp/krperm.txt（设备指纹缓存，不是授权文件，P20 结论复证）
      /data/data/com.kingroot.kinguser/files/kinguser.cfg、/dev/kinguser.req.cache、/data/security/spota
su 用法：-c/--command、-cn/--context、-d/--daemon、-i/--install（check and repair su files）、-h、-v
```

→ **授权 = 广播给 KingUser App（显式组件）→ App 连回 socket 回一句 ALLOW**。
没有 App = 没人应答 = `[-] Connection to ui timed out`（每次 ~32s）。

## 三、当场实测（本次全部真机证据）

| 试验 | 结果 | 结论 |
| --- | --- | --- |
| `su --version` / `su --help` | **正常输出 `3.79:kinguser_su`** | su 本体完好、不需要授权也能跑 |
| `su -c id` / `su 0 id` | `[-] Connection to ui timed out` | 只在授权环节卡住 |
| `su -d`（起守护） | `[-] Unable to start daemon : daemon is running` | **守护进程一直在跑**（ps：pid 2124/2126 均为 root 的 `/system/xbin/ku.sud`） |
| `su -i`（修复模式） | 立即返回、无输出、无日志 | 修复模式没做事（也修不了 App） |
| 装**同名**包 `com.kingroot.kinguser`（我写的应答器） | **`INSTALL_FAILED_UID_CHANGED`** | 幽灵数据目录 `/data/data/com.kingroot.kinguser`（uid **10003**）挡住；新装包只会拿到 10022+ 的 uid |
| 装**不同名**包 + 注册同 action 的 receiver | 收不到广播（无任何日志） | 广播是**显式指定组件**的，只有同名包收得到 |
| 探针直连 `@com.kingroot.kinguser.su.379` | 连上，但服务端**立刻关闭**（read=-1 / Broken pipe） | 守护进程只认特定协议（或校验对端 uid），普通 App 说话无效 |
| setuid 全量扫描 `/system /vendor /sbin` | 只有 4 个：`netcfg`(setgid、750、不可用)、`ku.sud`/`.ku`/`isu`（**三个是同一个文件**，md5 完全相同） | 没有新的提权面 |
| `/proc/net/unix` | 可读；守护进程持有 `su.379` + `policy.monitor.379` | 以后可用它观察 socket 生命周期 |

**顺手清理**：上个会话留下的 `com.kr.helper`（假授权服务，uid 10020）当时还活着，**在疯狂重复连接** `ku_server`（几百个连接）→ 已 `force-stop` + `pm uninstall` 清掉。

## 四、结论：root 只剩两条路

| 路 | 说明 | 评价 |
| --- | --- | --- |
| **A. 刷机（T65/MfgTool）** | 05/06 已把 runbook + 同板校验清单写好；刷完 = 博阅系统，root 看包 | **唯一确定性路径**；代价是换 ROM（EPD 波形/京东预置都没了）+ i.MX6SL DDR 参数不匹配才有变砖风险 |
| **B. 逆向守护进程协议** | 守护进程是 root 且**活着**，只要搞清它认什么协议/是否校验对端 uid，就有机会**不刷机拿 root** | 值得一试（手上已有 218KB 二进制 + 全部字符串）；专家给的星级也是 ★★★★☆ |

**已经被证伪、不要再试的**：同名包冒名（UID_CHANGED 死锁）、不同名接广播（显式组件）、直接连 socket 回 ALLOW（服务端拒）、setuid 面（只有同一个 su）、`su -i` 修复模式、`krperm.txt`（是指纹不是授权）。

## 五、下一步建议（给用户拍板）

1. **B 先试 3 小时**：反汇编 `ku.sud` 找「客户端连守护进程」那段，看请求/应答的确切字节与是否 `SO_PEERCRED` 校验；
   - 若能伪造 → 直接 root（不刷机、零风险）；
   - 若发现校验对端 uid 或签名 → 立刻停，转 A。
2. **A 并行准备**：找 T65 线刷包（社区/客服/群文件）+ 做同板校验（`ucl2.xml` 分区表、`u-boot.imx` 字符串、DDR 参数）——
   这步不需要设备冒险，纯离线核对。
3. **刷机前必做**：再跑一次全量备份（`/sdcard` 已有 140MB tar + APK 包，但 **/data/data 里的书签/进度** 值得单独再导一次）。

## 六、本次新增文件

- `D:\jdread\ku-decoy\`：探针 App（包名 `com.jdread.kudecoy`，含 SuRequestReceiver + socket 探针）——**已装机**，用途是"如果哪天同名包能装了，直接改包名就能用"。
- `D:\jdread\device-tmp\kingroot\`：`ku.sud.bin`（218KB 原件）、`ku.sud.strings.txt`（4874 条字符串）、`krsh.strings.txt`、`netcfg.bin`。
- `D:\jdread\device-tmp\su-daemon-test.sh`：守护进程/su 行为的可重复测试脚本。

---

## 七、B 路线（反汇编）进展 —— 2026-10-01 19:00

**二进制性质**（这决定了工作量）：
- `/system/xbin/ku.sud` 218KB，**32 位 ARM、静态链接、已 strip、PIE**：没有 `.dynsym`/`.plt`/`.dynamic`，
  地址靠 `.data.rel.ro.local` 里的**重定位指针表**（VA 0x3b7a0，424 个 u32，其中 250 个指向 `.rodata` 字符串）。
  → **所以"字符串 xref"这类常规做法全部落空**（已试 4 种：PC 字面量池 / movw-movt / 4 字节地址搜索 / 全文件指针搜索）。
- 用 `.ARM.exidx`（654 个函数条目）逐函数反汇编是**可行**的路子（脚本已就绪：`device-tmp/kingroot/re_kusu5.py`）。

**顺手挖到的线索**：指针表里有成对的「包名 + 40 位十六进制串」，形如
```
com.kingroot.kinguser  ← 191240FCB048127DB9110D1B...
com.cafeteam.user      ← C1333C795C2F8091653508F3...
```
看起来是**可信调用者（包名+签名）白名单**。

**当场验证（已证伪）**：`com.cafeteam.user` 这个包名当时没被占用，我做了个同名 App（`D:\jdread\ku-cafe\`，包里让它起进程调 su），
真机结果：**仍然是 `[-] Connection to ui timed out`**（caller_uid=19001）。
→ 结论：**该白名单不是"按包名/uid 放行"**（至少不在这条路径上）；这条路不再试。

**要继续 B 需要做什么**（给下一个接手的人）：
1. 用 exidx 的函数表把 `.data.rel.ro.local` 的**索引访问点**找出来（代码里是 `ldr rX,[rBase,#off]`，要先把 rBase 的来路跟到，
   通常来自 `.got` 里的 GOT 基址）；
2. 锁定 `su.379` 客户端那段（会先 `socket()`+`connect()` 到抽象名，再 `write()` 一个结构）+ 守护进程接收端（`accept`→`read`→比较字符串）；
3. 判据：请求结构里若有 **`SO_PEERCRED`（getsockopt 17/17）校验** → 此路死，转刷机；若只校验协议字段 → 可伪造 → 直接拿 root。

**成本估计**：静态 PIE + strip，没有符号可用，估计 **3–6 小时**专注工作；成功率我给 **40–50%**（关键风险是守护进程可能校验对端 uid）。

## 八、B 之外的顺手结论

- 探针 App 现状：`com.jdread.kudecoy`（同名应答器 + socket 探针）与 `com.cafeteam.user`（白名单探针）**都还在设备上**，
  无害、可随时 `pm uninstall`；源码在 `D:\jdread\ku-decoy\` 与 `D:\jdread\ku-cafe\`。
- 工具链：本机 Python 3.12 已装 **capstone 5.0.7 + pyelftools**（`python -m pip install capstone pyelftools`），
  反汇编脚本：`device-tmp/kingroot/re_kusu{,2,3,4,5}.py`、`elfinfo.py`、`ptrscan.py`。
- 二进制原件与字符串：`device-tmp/kingroot/`（ku.sud.bin 217964B、krdem.bin 220028B、netcfg.bin、krsh/dotku/isu、字符串 dump）。

---

## 九、【结论】B 路线（伪造授权）已终结 —— 只能刷机（2026-10-01 19:10）

### 决定性证据（真机实测）

跑 `/system/xbin/su -c id` 时，`/proc/net/unix` 里会**新出现**一行：

```
00000000: 00000002 00000000 00010000 0001 01 31560 /dev/kinguser.req.cache/.socketH24413
```

—— 这就是 su 建的"等授权"socket（文件系统路径、随机后缀）。它的属性是：

```
srw------- 600 uid=10003 gid=10003     ← 只有 uid 10003 能连
drwxrwx--x 771 uid=10003 gid=10003     ← /dev/kinguser.req.cache 目录（能穿、不能列）
```

而且进程表显示 `su`（pid 24998/24999）是 **root** 起的，却**故意把 socket 的属主降成 10003**
—— 也就是"只有原版 KingUser App 的身份才能给人授权"。

### 我们试过、全部被挡

| 尝试 | 结果 |
| --- | --- |
| 抢答器 App 轮询 `/proc/net/unix` 找到 socket 路径 | ✓ **成功发现路径**（`/dev/kinguser.req.cache/.socketNNNN`） |
| 连上去回 `ALLOW` | ✗ **`IOException: Permission denied`**（600 + uid 10003，我们不是 10003） |
| 装同名包 `com.kingroot.kinguser` 冒充 | ✗ `INSTALL_FAILED_UID_CHANGED`（幽灵数据目录 uid 10003） |
| 用别的包名接显式广播 | ✗ 收不到（广播锁死组件） |
| 直接连守护进程抽象 socket `@…su.379` | 连得上（抽象 socket 无权限位），但**发垃圾即被断开**；且它最终仍要问 App |
| 同名 `com.cafeteam.user` 白名单 App | ✗ 仍超时（白名单带**厂商签名**，伪造不了） |

**关键卡点**：uid 10003 这个身份 = 原版 KingUser 包。要拿到它，要么装回那个包（被幽灵目录挡死），
要么有 root（循环）。**没有第三条**。

### 因此

**root 的唯一路径 = 固件重刷**（05/06 的 runbook）。B 路线到此为止，不要再投入时间反汇编协议——
即使解出协议，服务端仍然要 uid 10003 的连接，破不了。

> 反汇编的资产仍然保留（`device-tmp/kingroot/`：ku.sud/krdem 原件 + 字符串 + 5 个分析脚本 + callmap.json），
> 万一以后有 root 了，这些能用来理解 KingRoot 的行为（比如做彻底卸载）。

### 探针 App 处置
`com.jdread.kudecoy`（应答器+抢答器）、`com.cafeteam.user`（白名单探针）已 force-stop；两者无害，
需要时 `pm uninstall` 即可。源码：`D:\jdread\ku-decoy\`、`D:\jdread\ku-cafe\`。

---

## 十、出路：不是"把原版塞回去"，而是"塞一个替身"（2026-10-01 19:15）

用户问：能不能把 KingRoot 塞回去让 root 线路恢复？——**原版塞不回去**（幽灵目录 10003 → UID_CHANGED；删它要 root），
**但替身可以**，而且替身已经做好了：

- 挡住一切的是 **uid 10003 这个身份**（= 原版包的 uid）。只要这个身份能重新分配，链路就活了。
- **`/data` 一旦格式化**，幽灵目录消失 → 包名空出来 → 装我们的替身（包名 `com.kingroot.kinguser`）→ 拿到**新 uid** →
  证据表明 su 是按 `/data/data/com.kingroot.kinguser` 的属主来决定授权 socket 的属主（socket 与目录同为 10003，
  且该路径硬编码在 su 的字符串里）→ **新 uid 会被 su 采用** → 替身就能连上那个 600 的 socket 回 `ALLOW` → **root 回来**。
- 替身：`D:\jdread\ku-kinguser\out\kinguser-standin-signed.apk`（8.7KB）；
  刷后 runbook 见 `05` 新增的第 7 节。

**风险/前提**：① 需要 /data 被格式化（刷机或只擦 data 分区）；② 刷进来的新系统里仍要有 `/system/xbin/ku.sud`
（T65 整包可能不带 → 那就用博阅系统自己的 root 方案，或把备份的 `ku.sud` 推回）。
