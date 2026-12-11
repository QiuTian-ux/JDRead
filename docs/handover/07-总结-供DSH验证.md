# 07 · 全程总结（供 DSH 交叉验证用）· 2026-10-01 晚

> 写给：DSH（拥有 9-28 至 9-30 的完整会话记录，可逐条核对本总结的事实性陈述）。
> 写手：GLM/ZCode（9-30 下午 ~ 10-01 晚的执行者）。
> 验证方式：每条陈述后附【证据】指针，DSH 按指针核对自己的记忆/日志/设备现状。

---

## 一、时间线总览

| 时段 | 事件 |
| --- | --- |
| 9-28 全天（DSH） | 触摸禁用、零风险批、按键实测、ElderHome 诞生、五键方案前身 |
| 9-30 上午（GLM 接手收尾） | 五键方案回归验证（w5/w7 截图）；「返回书架」落点 bug 修复（onNewIntent 缺失） |
| 9-30 下午 | 白屏三连修：v1 僵尸窗口（删双重 finish）、v2 CLEAR_TASK 重建、**v3 终修（closeDetail 补 overlayLayer 白底清除——真正根因）**；WASD 的 A 键修复（keylayout 误映射 CTRL_LEFT，应用层双补） |
| 9-30 傍晚 | **KingRoot 省电拆弹**：debuggerd 假货换真身（.krsh 链永久断）、applib 六文件 chmod 000+chattr +i、Kinguser.apk 000+i → **su 授权断裂（32s 超时拒绝）** |
| 9-30 深夜~10-1（WB/WorkBuddy） | ElderHome P16–P49 排版大工程（另一条线，见 00/01 文档） |
| 10-1 全天（GLM） | root 恢复攻坚：11 条通道全试败（见 06 文档）；完整备份（255MB）；用户恢复出厂（未解锁，/system 不清）；官方 update.upx 推送+弹窗成功但「立即执行」静默失败（更新器 disabled+pm enable 需 root）；BT 键鼠配对成功；T65 线刷同族确认（ODM=博阅） |

## 二、ElderHome 修复清单（全部装机验证）

1. **白屏 v3 终修**：`closeDetail()` 补 `overlayLayer.setBackgroundColor(TRANSPARENT)`——showDetail 铺的白底没清，全屏白幕盖内容层。此前 v1（删双重 finish）/v2（CLEAR_TASK 重建）各修一层但未除根。【证据：w7 系列截图，分析-阶段25 §9.5】
2. **「返回书架」落点**：HomeActivity 补 `onNewIntent(){setIntent()}`——CLEAR_TOP 复用实例时 extra 被旧 intent 吞。【证据：w4/w5 截图，§7】
3. **僵尸窗口**：returnToShelf/returnHome 删多余 `finish()`（CLEAR_TOP 已结束 Activity，双 finish 致窗口残留占焦点）。【证据：mCurrentFocus 指向已 finish 的 TextReaderActivity，§8】
4. **A 键失效**：keylayout v2 把 key 30 误映射 CTRL_LEFT（应为 DPAD_LEFT）→ KeyRouter 补 CTRL_LEFT→LEFT + 主页 onKey 补全四向 focusSearch。【证据：w9 系列，写入快照】
5. 遗留（未修，root 相关）：preBooksConfig 删除、.kl 文件级修正（klv3 已备）。

## 三、KingRoot 拆弹与 su 断裂（事故定责）

- **目的**：消除后台常驻耗电（kr_guard/.krsh/ktools 守护链 + 5 个唤醒闹钟）。
- **达成**：守护链永久拆除（debuggerd 真身归位后 .krsh 不再重生），闹钟清零——省电目标本身完成。
- **代价**：锁死 Kinguser.apk（000+i）与 applib 六件（000+i）→ ku.sud（setuid su 本体，完好）授权时连不上 KingUser UI → su 全断。
- **死锁**：解锁需 root；root 需 KingUser 运行；KingUser 需 APK 可读。恢复出厂（用户 10-1 已做）只清 /data，/system 锁原样。【证据：恢复出厂后 ls -la Kinguser.apk 仍 000、su 仍 32s 超时】

## 四、root 恢复 11 条通道全部失败（详见 06 文档）

dirtycow 已修补 / CVE-2013-6282 已修补（EFAULT 实测+18.9MB 全零转储）/ futex 链原语依赖 6282 同款路径 / recovery 三重死（白屏+无adbd+/cache 0770）/ KingUser 重装双死锁（UID_CHANGED+签名）/ pm enable 需 root（SecurityException logcat 实锤）/ ctl.start 不传参 / krperm 七格式无效 / fb_mem 驱动校验 / 官方 upx 更新流程静默失败（更新器 disabled）/ 杂项全无（sshd/rftesttool/kallsyms/run-as/gdosd 注入）。
**高人复核意见（10-1）**：判断合理，排序调整为 线刷★★★★★ > ku.sud 逆向★★★★☆ > upx 解密★★★☆☆ > 继续 CVE ★☆☆☆☆。

## 五、当前设备状态（10-1 晚实测）

- 系统正常：ElderHome 可用（阅读/五键/键鼠全通），书库 7 本（恢复出厂后 /sdcard 被清，书籍从 PC 备份可回推）
- root：无（su 断）
- 触摸：禁用中（开机脚本自动执行；BT 键鼠可用）
- 更新器 com.onyx.android.update：disabled（pm enable 需 root，无法启用）
- 京东阅读 com.onyx.jdread：enabled+unblocked（更新弹窗可触发）
- 蓝牙：BT5.2 Mouse + Bluetooth Keyboard 已配对连接

## 六、备份资产清单

| 位置 | 内容 |
| --- | --- |
| `D:\jdread\backup-pre-reflash-20261001\` | sdcard-full.tar（140MB 全量）/ ElderHome APK（346KB 装机版）/ apkupdate+JDRead 系统 APK / root 脚本原件 / 禁用包清单 / 系统状态 / jdread1-layout.txt（分区布局） |
| `D:\jdread\backups\kingroot-teardown\` | KingUser 原版全套 + testkey 对 |
| `C:\Users\Cwl\Downloads\05a94f54...upx` | 官方固件 350MB（=原厂镜像的唯一替代备份） |
| 设备 /sdcard | 交接-05/06 文档、jdread1-layout.txt、kr-backup |
| 【新发现·限制】 | 分区级 dump（boot0/boot1/p1/p2/p5/p9）**不可行**——节点全 0600 root:root，无 root 读不了。线刷的"原厂保险"只能依赖官方 upx（加密）+ MfgTool USB 下载模式本身可救砖 |

## 七、剩余路线（高人校准后）

1. **T65/Venus MfgTool 线刷**（ODM=博阅已确认，升级孔在 USB/TF 口之间）：拿到包 → 只做四件事给高人看（文件树/ucl2.xml/u-boot.imx strings/boot.img 大小）→ 同板校验（重点 i.MX6SL DDR 参数与分区表）→ 刷。刷后=博阅系统（去京东化达成），root 看包。
2. **ku.sud 逆向**：定位 connect/send/recv/SO_PEERCRED 校验点——若只验 socket 名+协议则有伪 server 机会；若 SO_PEERCRED 验 uid==10003 则死。二进制已备份 PC（.kr-su，217964B）。
3. **update.upx 解密**：密钥在本机 OTA/主 APK 内未直接找到；110 公共密钥不匹配；需逆向 apkupdate-release.apk 的解密调用链（AES-CFB，首块 PK 头可秒验）。

## 八、给 DSH 的验证点（建议抽查）

1. 分析-阶段25 §7/§8/§9.5 的截图证据与修复描述是否与会话记录一致；
2. backup-pre-reflash-20261001 的 tar 完整性（可解包抽查 .gdos/settings.json）；
3. 设备现状抽查：`su -c id`（应 32s 超时）、`ls -la /system/app/Kinguser.apk`（应 000）、`pm list packages -d`（应含 onyx.android.update）；
4. jdread1-layout.txt 与您侧任何历史分区记录的一致性。
