# 极简桌面 v2 · 网络传书版（2026-09-28）

包名 `com.jdread.elderhome`　版本 2.0　APK 17 KB　md5 `bdb1b59832b84e9a8beb2721c08acc88`

## v2 相比 v1 的变化
| 项 | v1 | v2 |
| --- | --- | --- |
| 入口 | 5 个（含已失效的“系统桌面”） | **6 个**：继续阅读 / 网络传书 / 文件管理 / 设置 / WiFi / 前光 |
| 传书 | 无 | **桌面内置 HTTP 传书**（电脑浏览器上传，存到 /sdcard/Books） |
| 底部状态行 | 无 | 有：显示传书开关状态与访问地址 |
| 权限 | 无 | INTERNET / 读写外部存储 / 网络状态（用于传书） |

## 网络传书怎么用
1. 设备连上 WiFi（按桌面「WiFi」进入设置，或用键盘走焦点）
2. 桌面上按「网络传书」→ 底部状态行显示 `传书已开启 —— 电脑浏览器打开 http://192.168.x.x:8080`
3. 电脑浏览器打开这个地址 → 选书 → 点「上传到阅读器」
4. 书落到设备 `/sdcard/Books`，回桌面按「继续阅读」就能看到
5. 再按一次「网络传书」可关闭服务（省电）

## 实测记录
- adb 注入按键验证：焦点随方向键移动、确定键开启服务；设备端 `netstat` 确认 8080 在监听
- 真机上传：用 `curl -F "files=@本地文件" http://127.0.0.1:8080/upload`（经 adb forward）上传成功，文件确实出现在 `/sdcard/Books`
- 说明：PowerShell 的 `Invoke-WebRequest -Body <byte[]>` 会把 body 重新编码导致服务端收不到分隔符——这是**客户端**问题，浏览器与 curl 均正常

## 从旧 E-Ink 桌面里挖到、值得保留的功能（备查）
反编译它的资源与字节码后看到的实用能力：
```
网络传书（内置 Apache FtpServer，ftp_addr / ftp_status / ftpPort）
设置默认路径（书库目录）、设置字体大小
亮度调节（brightness_on/off + 进度条）、一键锁屏（ic_onekeylock）
显示状态栏 / 显示 WiFi 名字 / 显示分隔线 / 显示自定义图标
电池状态（BatteryView：低电/过热/充满）、管理应用（选择首页显示哪些 App）
文件浏览（activity_file_manager）
```
→ v2 已经实现其中最有价值的一项：**网络传书**（用自研 HTTP 服务替代它的 FTP，兼容性更好：浏览器直接用）。
其余（一键锁屏、亮度、字体大小、显示开关）可以在后续版本按需加。

## 更新与回滚
```bash
# 改完代码重新构建
D:\jdread\ElderHome\build.bat
# 覆盖安装（保留数据）
adb install -r D:\jdread\ElderHome\out\elderhome-signed.apk
# 回滚到旧 E-Ink 桌面
adb shell "su -c 'pm enable cn.modificator.launcher'" && adb reboot
```

## 备份
`D:\jdread\backup-snapshot-2026-09-28\`（含旧桌面 APK + 数据、系统文件快照、keylayout、v1/v2 APK、设备状态、MANIFEST-md5.txt）
