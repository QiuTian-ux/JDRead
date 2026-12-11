# 分析-阶段53 · root 成功：完整配方、验收与踩坑

**日期**：2026-10-01
**结论**：**A 机（珍藏自用机 `<REDACTED-SERIAL>`）root 已成功并验收通过。**
**执行者**：DSH session `session-13c8b06b-7f2e-4b27-8c20-e2db747b66f8`
**依据**：用户提供 [cnblogs 教程](https://www.cnblogs.com/arbo/p/14619813.html)（KingRoot 3.5 PC 版 + 官方 OTA 后重做）

---

## 一、验收证据（2026-10-01 22:15）

| # | 项目 | 命令 | 结果 |
| --- | --- | --- | --- |
| 1 | su 身份 | `su -c id` | `uid=0(root) gid=0(root)` ✓ |
| 2 | root 写 /system | `su -c 'mount -o remount,rw /system; touch /system/DSH_ROOT_TEST'` | 文件创建成功，`SYSTEM_WRITE_OK` ✓ |
| 3 | root 读受限区 | `su -c 'ls /data/misc/wifi/*.conf'` | 读到 `/data/misc/wifi/p2p_supplicant.conf` ✓ |
| 4 | 授权 App | `pm list packages \| grep kinguser` | `package:com.kingroot.kinguser` ✓ |
| 5 | 守护进程 | `ps \| grep kd` 等 | `KRS\|STAT\|SUCC ping kd`、`ping_kd_result: true` ✓ |
| 6 | 安装限制 | `adb install` | 不再报 `INSTALL_FAILED_USER_RESTRICTED` ✓（见 §四） |
| 7 | 用户数据 | `ls /sdcard/.gdos/` | `books.db`、`library.json`、`state.txt` 完好 ✓ |

---

## 二、完整配方（可复现）

### 0. 前置：开启开发者权限（官方口径）

设置 → 设备名称 → 密码设置：密码 `0423` + 手机号；再进 设备信息 → 连点「系统版本」→ 出现「已开启开发者权限」。

### 1. 用 KingRoot 3.5 PC 版 root

- 工具：`D:\jdread\reverse\kingroot-pc\kr-342398.exe`（31.75 MB，md5 `180C83FD0DC267CECC174675910CEC52`）
- **先 `adb kill-server`**（见踩坑 ①），再启动 EXE，等它识别设备，点 **Try to Root**，约 1–3 分钟。
- 成功后它会显示绿色 **Successfully Gained Root**。
- 它会把流程落盘到 `%APPDATA%\KingRoot\3.5.0\root\root_1_1446539077_001_1\`：
  `run_for_kr.bat`（明文脚本）、`kr_asec`（939 KB 漏洞利用）、`cwmd_new`/`twrpd_old`（假/原 adbd）、
  `su`/`xsu`（217,964 B）、`Kinguser.apk`/`xkinguser.apk`（13,232,672 B）、`toolbox`、`krcfg.txt`。

### 2. 提权原理（读 `grabbed\pc-direct-root.sh` 得知）

```
adb push {cwmd_new, twrpd_old, toolbox, krcfg.txt, su, Kinguser.apk, kr_asec} → /data/local/tmp
adb shell "/data/local/tmp/kr_asec -k /data/local/tmp/krcfg.txt"
   └─ 输出含 NEED_RESTART_ADB → kill -9 真 adbd → 换假 adbd → adb kill/start-server
   └─ 再执行一次 kr_asec → 完成
SuInstall.exe --check     → adb shell reboot
```

- **提权手法**：脚本里的 `cat_debuggerd()` 把 `/system/bin/debuggerd` 备份为 `debuggerd_real`，
  再换成自己的；**利用系统在进程崩溃时以 root 调用 debuggerd 的机制拿到 root**。
- `krperm.txt` 里留有证据：`[/system/bin/debuggerd] begin ... uid=0(root) ... API_LEVEL=19 ... armeabi-v7a`。

### 3. 卡住的地方与其解法（本次的关键）

| 卡点 | 现象 | 解法 |
| --- | --- | --- |
| 工具看不到设备 | 一直 `Device undetected` | `adb kill-server`（它的 adb 是 v31，新工具是 v41，**互杀服务端**） |
| 授权 App 装不上 | `pm install` 被白名单拦（`SU_CKECK_ERR_APK`，RetCode 6） | **把 `/system/build.prop` 的 `ro.build.type=user` 改成 `eng`** → `isApplicationRestricted()` 第一行 `if (Build.TYPE.equals("eng")) return false` 直接放行 |
| 装 App 报 `INSTALL_FAILED_UID_CHANGED` | 残留目录 `/data/data/com.kingroot.kinguser` 的 uid 是老的 10003 | **`rm -rf` 删不掉**（toybox 报 `Directory not empty`）→ 改用 **`mv /data/data/com.kingroot.kinguser /data/local/tmp/ku_old_dir`** 搬走 → 紧接着 `adb install` **Success** |
| 改不了流程脚本 | 脚本是运行时生成、跑完即删 | **注入器**：每 100 ms `adb shell "grep -c MARKER <脚本> || true"`，返回 0 就 `adb shell "echo '命令' >> <脚本>"`（**该脚本以 root 执行，所以我们的命令也以 root 执行**）；本次实际把改造块**插在脚本最前面**（追加在末尾会因脚本中途退出而不执行） |
| 静音器被杀 | KingRoot 守护上线后清理无关进程 | 加**看门狗** `/data/local/tmp/mute-watchdog.sh`（死即重启 `touchgrab`） |

---

## 三、踩坑清单（血泪版）

1. **adb 版本互杀**：老 root 工具自带 adb server v31，与本机 v41 客户端互相 kill。跑工具期间**别用自己的 adb**。
2. **`rm -rf` 对残留 app 目录无效**（即使 root）：`rm failed for …, Directory not empty`。**用 `mv` 搬走**。
3. **设备上 `lsattr`/`chattr` 不存在**（toybox 没有），别指望用它查 immutable 属性。
4. **KingRoot 的流程会回滚**：它的自检失败（RetCode 6）会把装进去的东西撤掉 → 看起来像"我明明放进去了怎么又没了"。
5. **脚本注入要插在最前面**：追加在末尾时，脚本中途 `exit` 就轮不到执行（本次实测：追加 62 次全无效果，前置一次成功）。
6. **PowerShell 写含中文的 `.ps1` 必须 UTF-8 带 BOM**，否则解析报一堆莫名错误；最稳是纯 ASCII 内联 `Start-Job -ScriptBlock {...}`。
7. **Windows 截图自绘窗口**：`PrintWindow` 对 DirectUI 无效；要 `SetProcessDPIAware()` + `SetForegroundWindow()` + `CopyFromScreen`，否则坐标会因 DPI 缩放全偏（780×482 vs 实际 1089×673）。
8. **改 `ro.build.type=eng` 有副作用**：`eng` 版偏调试（部分行为/日志不同，理论上可能影响 OTA 判断）。这是为了绕白名单做的取舍，**回滚方式**：`/system/build.prop.dshbak` 是原始备份，`su -c 'cp /system/build.prop.dshbak /system/build.prop'` + 重启。
9. **每轮 adb 命令都带 `-s <REDACTED-SERIAL>`**（B 机将来接入时避免串机）。

---

## 四、白名单限制的状态

原限制（`services.jar` → `PackageManagerService.isApplicationRestricted`）：

```java
if (Build.TYPE.equals("eng")) return false;                    // ← 我们现在走这条
if (pkgName.startsWith("com.onyx")) return false;
if (白名单.contains(pkgName)) return false;                     // framework-res res/raw/jdread.json
return true;   // → INSTALL_FAILED_USER_RESTRICTED(-0x6f)
```

- **现状**：`ro.build.type=eng` → **限制对任何包名都不再生效**，`adb install` / `pm install` 全通。
- **替代方案（若将来要把 build.prop 改回 user）**：用 root 把 `services.jar` 里的
  `isApplicationRestricted` 改成直接 `return false`（反编译产物在 `D:\jdread\reverse\services-smali\`，
  方法在第 12414 行），然后 `su -c` 覆盖 `/system/framework/services.jar` + 重启。

---

## 五、资产清单（都在电脑上，别重复造）

| 路径 | 内容 |
| --- | --- |
| `D:\jdread\reverse\kingroot-pc\kr-342398.exe` | KingRoot 3.5 PC 官方安装包 |
| `D:\jdread\reverse\kingroot-pc\entries\` `good\` | 抠出/修正后的全部载荷（含 `su`、`kd`、`ktools`、`libtosprotection.so`） |
| `D:\jdread\reverse\kingroot-pc\grabbed\pc-direct-root.sh` | **39 KB 明文提权剧本**（最值钱） |
| `D:\jdread\backup-kingroot-3.5-flow\` | PC 侧流程目录备份（`run_for_kr.bat` 等 22 个文件） |
| `D:\jdread\reverse\touchgrab\` | 触摸静音器源码/二进制/一键脚本/看门狗 |
| `D:\jdread\reverse\services-smali\` | `services.jar` 反编译产物（白名单逻辑） |
| `D:\jdread\backup-A-珍藏自用机-<REDACTED-SERIAL>\` | 530 MB 全量备份（`/sdcard`、固件、书库、进度） |

---

## 六、root 之后还剩的可做项（未做）

1. **触摸永久禁用**：把断触块写进 `/system/etc/install-recovery.sh`（该文件带 append-only，用 `>>` 追加），
   重启即生效 —— **现在有 root，可以做了**。当前用的是临时方案（`mute-watchdog.sh`，不跨重启）。
2. **KingRoot → SuperSU**：去掉 KingRoot 的广告与常驻（教程第五步，工具 `rmkingroot_v1.0`）。
3. **build.prop 回滚 + 改 services.jar**（若想摆脱 eng 模式，见 §四）。
4. **B 机**（第二台同型号）仍可作为参照机/供体/测试台（见 `机器身份卡.md`）。

---

## 七、给用户的结论

**"root 这条线"到此结束：设备已完全解锁** —— 能装任意应用、能改系统文件、进程有 root。
**用户数据（书、阅读进度、设置）全程完好。** 期间为了绕厂商限制，把 `ro.build.type` 改成了 `eng`
（可回滚，见踩坑 8）。
