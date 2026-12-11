# JDRead 零风险批 · 执行与验证记录

时间：2026-09-28

## 一、本次执行（全部可逆，未删任何 APK）

| 项目 | 改动前 | 改动后 |
| --- | --- | --- |
| window_animation_scale | null（默认有动画） | 0.0 |
| transition_animation_scale | null | 0.0 |
| animator_duration_scale | null | 0.0 |
| screen_off_timeout | 1800000 ms（30 分钟） | 300000 ms（5 分钟） |

用 `pm disable-user` 停用（APK 原地保留，`pm enable` 即可恢复）：

- com.shere.assistivetouch（EasyTouch 悬浮助手，/system/app/easytouch4.6.1.apk）
- com.android.soundrecorder（录音机，/system/app/SoundRecorder.apk）
- com.onyx.android.update（OTA，/system/priv-app/apkupdate-release.apk）
- com.kadbbz.smartcleaner（第三方清理器，/data/app/smartcleaner_3.0.1.apk）

## 二、重启验证（已通过）

- 四项设置全部保持：`0.0 / 0.0 / 0.0 / 300000`
- 4 个包重启后仍为 disabled-user
- 桌面正常：mHomeProcess = cn.modificator.launcher
- root 正常：`su -c id` = uid=0(root)
- 触摸仍被禁用：/dev/input/event1 = `c---------`
- 无启动异常、无 FC

## 三、一个没彻底解决的问题（需要你拍板）

`com.shere.assistivetouch`（EasyTouch）在 manifest 里声明了 **android:persistent="true"** 且是 SYSTEM 应用：

```
flags=[ SYSTEM HAS_CODE PERSISTENT ALLOW_CLEAR_USER_DATA ALLOW_BACKUP ]
User 0: installed=true blocked=false stopped=false notLaunched=false enabled=3
```

即使已被置为 disabled-user（enabled=3），**ActivityManagerService 开机时仍会按 PERSISTENT 规则把它拉起来**（重启后进程依旧在跑，RSS 约 28 MB，且会画悬浮层）。`am force-stop` 也只在当次有效。

要真正停掉，只能把它移出系统扫描路径（文件不销毁，随时可搬回）：

```bash
adb shell "su -c 'mkdir -p /data/local/tmp/removed-apps; mv /system/app/easytouch4.6.1.apk /data/local/tmp/removed-apps/easytouch4.6.1.apk.bak'"
adb reboot
# 回滚：把 .bak 改回 /system/app/easytouch4.6.1.apk 并重启
```

## 四、改动前 APK md5 留档

```
7ceb406f3963a7af02be4b01824519e8  /system/app/SoundRecorder.apk
65fb98fd21a884e050a2674e0187a572  /system/app/easytouch4.6.1.apk
c670e5dc3ae2da85bed680e6df467e84  /system/priv-app/apkupdate-release.apk
20aa47db95f1ad87da0e268828b74487  /data/app/smartcleaner_3.0.1.apk
```

## 五、回滚

双击运行 `D:\jdread\rollback-zero-risk-batch.bat`：恢复三项动画 1.0、息屏 30 分钟、`pm enable` 四个包。

## 六、顺带发现的 /data/app 遗留物（后续可清理）

- Touch Blocker_3.1.4（手机防误触汉化）—— 之前防误触用的，现在触摸已在设备节点层禁用，可卸
- Touch Protector_4.6.4 —— 同上
- mark.via.apk（第三方浏览器）
- pmfwc1.6.0_anfensi.com.apk（第三方，来源不明，建议卸）
