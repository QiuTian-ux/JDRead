package com.jdread.elderhome;

import android.view.KeyEvent;
import android.view.View;

/**
 * 页面接口：所有页面（含二级、三级页）统一实现它，
 * 这样「显示 → 返回 → 刷新」三件事都由桌面统一调度，不再各写各的。
 *
 * 约定：
 *   · 页面上不放「返回」**按钮**；列表页用首/末行的「← 返回」行给出路
 *     （因为本设备只有 上/下/左/右/确定 五个键，没有返回键；返回键有就更好，但不能只靠它）
 *   · onKey 只有在需要抢键（长按、左右调值）时才返回 true，其它交给系统做焦点导航
 */
interface Page {

    /** 页面标题（面包屑与标题栏都用它） */
    String title();

    /** 页面视图 */
    View view();

    /** 每次被显示时调用（刷新状态） */
    void onShow();

    /** 按键按下：返回 true 表示已消费，不再往下传 */
    boolean onKey(int keyCode, KeyEvent event);

    /** 按键抬起：长按判定用（返回 true 表示吞掉，避免误触发列表点击） */
    boolean onKeyUp(int keyCode, KeyEvent event);
}
