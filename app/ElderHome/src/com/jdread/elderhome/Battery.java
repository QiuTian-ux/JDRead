package com.jdread.elderhome;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

/**
 * 电量读取统一入口（P6）。
 *
 * 以前这段「registerReceiver(null, ACTION_BATTERY_CHANGED) + EXTRA_LEVEL/EXTRA_SCALE 换算」
 * 在 HomeActivity 里写了两遍、睡眠屏又写一遍（审计 R4）。现在只留这里一份。
 */
final class Battery {

    private Battery() {
    }

    /** 原始电量广播（读不到返回 null）；需要电压/温度/健康这些细节时用它 */
    static Intent raw(Context c) {
        if (c == null) {
            return null;
        }
        try {
            return c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        } catch (Throwable t) {
            return null;
        }
    }

    /** 电量百分比（0-100）；读不到返回 0 */
    static int level(Context c) {
        Intent b = raw(c);
        if (b == null) {
            return 0;
        }
        try {
            int l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
            int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            return scale > 0 ? (int) (l * 100L / scale) : l;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 充电状态文字 */
    static String statusText(Intent b) {
        if (b == null) {
            return "未知";
        }
        int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        if (status == BatteryManager.BATTERY_STATUS_CHARGING) {
            return "充电中";
        }
        if (status == BatteryManager.BATTERY_STATUS_FULL) {
            return "已充满";
        }
        if (status == BatteryManager.BATTERY_STATUS_DISCHARGING) {
            return "放电中";
        }
        return "未知";
    }

    /** 健康状态文字 */
    static String healthText(Intent b) {
        if (b == null) {
            return "未知";
        }
        int health = b.getIntExtra(BatteryManager.EXTRA_HEALTH, -1);
        if (health == BatteryManager.BATTERY_HEALTH_GOOD) {
            return "良好";
        }
        if (health == BatteryManager.BATTERY_HEALTH_OVERHEAT) {
            return "过热";
        }
        return "一般";
    }
}
