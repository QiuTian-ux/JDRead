@echo off
chcp 65001 >nul
title JDRead 零风险批 - 回滚脚本
echo ============================================
echo  JDRead 零风险批回滚（恢复动画/息屏/4 个应用）
echo ============================================
echo.

echo [1/4] 恢复动画缩放（1.0 = 系统默认）
adb shell "settings put global window_animation_scale 1.0"
adb shell "settings put global transition_animation_scale 1.0"
adb shell "settings put global animator_duration_scale 1.0"

echo [2/4] 恢复息屏超时 30 分钟
adb shell "settings put system screen_off_timeout 1800000"

echo [3/4] 恢复被禁用的 4 个应用
adb shell "su -c 'pm enable com.shere.assistivetouch'"
adb shell "su -c 'pm enable com.android.soundrecorder'"
adb shell "su -c 'pm enable com.onyx.android.update'"
adb shell "su -c 'pm enable com.kadbbz.smartcleaner'"

echo [4/4] 校验（下面应不再列出这 4 个包）
adb shell "pm list packages -d"
adb shell "settings get global window_animation_scale"
adb shell "settings get system screen_off_timeout"

echo.
echo 回滚完成。APK 全程未删除，无需还原文件。
pause
