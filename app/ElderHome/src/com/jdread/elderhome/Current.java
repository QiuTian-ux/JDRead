package com.jdread.elderhome;

/**
 * P83：记录当前前台 Activity。
 *
 * 为什么要有它：HTTP 遥控（HttpShareServer 的 /key 端点）收到"按一下右键"时，
 * 必须把按键注入到**正在显示的那个页面**——不然按键会打到底下看不见的桌面上。
 * HomeActivity 是常驻的（launcher），阅读器开在它上面，所以"谁在 onResume 谁就是当前页"。
 */
final class Current {

    private static android.app.Activity act;

    private Current() {
    }

    static void set(android.app.Activity a) {
        act = a;
    }

    static void clear(android.app.Activity a) {
        if (act == a) {
            act = null;
        }
    }

    static android.app.Activity get() {
        return act;
    }
}
