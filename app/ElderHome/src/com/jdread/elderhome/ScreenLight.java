package com.jdread.elderhome;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;

/**
 * 前光统一入口（P5/P34）：外壳、前光页都只从这里读写亮度节点。（息屏相关已随 P34 功能删除移除）
 *
 * 节点：/sys/class/backlight/pwm-backlight.0/brightness（0666，无需 root，0 = 关闭）
 * 痛点回顾：以前 HomeActivity 与 LightPage 各写一份读节点 + 最大值 64 硬编码的代码，
 * 息屏关背光又完全没人做；现在统一在这里，并且记住「息屏前亮度」以便唤醒恢复。
 */
final class ScreenLight {

    static final String NODE = "/sys/class/backlight/pwm-backlight.0/brightness";
    private static final String NODE_MAX = "/sys/class/backlight/pwm-backlight.0/max_brightness";
    private static final String KEY_LAST = "light";                     // 用户设定的亮度

    private ScreenLight() {
    }

    static int max() {
        return Math.max(1, readInt(NODE_MAX, 64));
    }

    /** 当前节点值；读不到返回 -1 */
    static int value() {
        return readInt(NODE, -1);
    }

    static int percent() {
        int m = max();
        int v = value();
        if (v < 0) {
            v = AppSettings.getInt(KEY_LAST, 0);
        }
        int k = Math.max(0, Math.min(m, v));
        return (int) Math.round(k * 100.0 / m);
    }

    static boolean setValue(int v) {
        int m = max();
        int k = Math.max(0, Math.min(m, v));
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(new File(NODE), false);
            fos.write(String.valueOf(k).getBytes("UTF-8"));
            fos.flush();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Throwable t) {
                    // ignore
                }
            }
        }
    }

    static boolean setPercent(int p) {
        return setValue(Math.round(Math.max(0, Math.min(100, p)) * max() / 100f));
    }

    /** 用户在前光页保存的值 */
    static void remember(int value) {
        AppSettings.putInt(KEY_LAST, value);
    }

    // P34：息屏/睡眠功能删除，offForScreenOff/restoreAfterScreenOn 已移除

    // P34：restoreUserValue 随息屏功能删除（唯一调用方 ScreenStateReceiver 已删）

    private static int readInt(String path, int def) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(path));
            String line = br.readLine();
            if (line == null) {
                return def;
            }
            return Integer.parseInt(line.trim());
        } catch (Throwable t) {
            return def;
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (Throwable t) {
                    // ignore
                }
            }
        }
    }
}
