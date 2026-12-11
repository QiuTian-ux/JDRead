# reverse —— 逆向过程中的自制脚本

这些是排查 JDRead1（Android 4.4 / API19）时写的一次性工具，**不是产品代码**，命名按用途直白取，
大多只在本机跑过一次。保留它们的原因是：同样的套路在别的旧设备上能直接复用。

| 目录 / 文件 | 干什么 |
|---|---|
| `kdump_check.py` / `kdump_scan.py` | 扫崩溃转储，定位异常记录与疑似指针 |
| `scan_hex.py` / `scan_keys.py` / `scan_keys2.py` / `try_keys.py` / `try_keys2.py` | 在分区镜像 / jar / 二进制里按字节模式找密钥与常量表 |
| `read_raw2.py` / `read_rawres.py` | 直接读 `resources.arsc` / raw 资源，绕开 aapt |
| `snap.sh` | 一趟抓齐设备状态快照（getprop / 分区 / 包清单 / 挂载） |
| `kingroot-pc/` | 拆解 PC 端一键 root 工具：`extract*` 解包、`elf*` 看 ELF 符号、`*_strings` 提字符串、`crc*` 校验、`scan_pc` 扫安装目录、`inject.ps1` 在它运行期往提权脚本里追加命令、`dshfix.sh`/`trigger.sh` 现场小工具 |
| `settings-survey/` | 反编译框架后做符号解析：`scan-dex.ps1` / `scan-framework.ps1` 找类与字符串，`resolve-r-ids.ps1` / `resolve-strings.ps1` / `map-classes.ps1` 把 `R.id` 与资源名对上 |
| `touchgrab/` | 无 root 静音触摸：`touchgrab.c` 用 `EVIOCGRAB` 独占 `/dev/input/eventX` 只读丢弃，`mute-touch.sh` 起停，`mute-watchdog.sh` 保活，`test-touchgrab.sh` 验证事件数归零 |
| `upx-decrypt/` | Boox 系 UPX 解包的**参考实现**（非本项目原创），配 `algorithm-zh_cn.md` 说明算法 |
| `pingpong/` | 2015 年 pingpong 提权路径的分析现场：`pingpong.c` 主流程、`exploit.c` 利用步骤、`pingpong.h`、`Android.mk` |

## 关于 `pingpong/`

**它在这里不是可编译的构建单元。** 两个 `.c` 都 `#include "exploit_utils.h"`，而该头文件从未落盘到本目录，
所以 `ndk-build` 会直接失败；`Android.mk` 只保留了当年模块的形状。保留它的目的是记录**当时的利用路径与判定点**
（内核地址范围、socket 造越界、pipe 布局、`commit_creds/prepare_kernel_cred` 的定位方式），而不是提供一个可运行的载荷。

这段代码针对的是 2015 年前后的 Android 4.x 内核；设备早已停产，目标机是作者本人持有的一台旧电纸书。
它没有任何通用性，也不含本项目的业务逻辑——README 其余部分才是这个仓库真正可复用的东西。

## 刻意没有放进来

| 内容 | 原因 |
|---|---|
| `kingroot-pc/grabbed/` | 从第三方工具里提取出来的脚本原文（不是自己写的） |
| `settings-survey/src-fw/`、`src-onyx/`、`apktool-res/` | 反编译产物（AOSP 与厂商代码），体积大且不该二次分发 |
| `jdreader/`、`framework-smali/`、`services-smali/`、`kingroot-repack/` | 同上，反编译 / 重打包中间产物 |

## 用之前

- 脚本里的路径大多是本机绝对路径（`D:\jdread\...`、`C:\Users\...`），换机器要改。
- 依赖 Python 3 标准库为主；`upx-decrypt/DeBooxUpx.py` 需要 `pycryptodome`（`pip install pycryptodome`）。
- `touchgrab.c` 交叉编译示例：`aarch64-linux-gnu-gcc -static -O2 touchgrab.c -o touchgrab`。
