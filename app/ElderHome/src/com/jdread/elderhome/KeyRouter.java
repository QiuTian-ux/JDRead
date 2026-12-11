package com.jdread.elderhome;

import android.view.KeyEvent;

/**
 * Navigation Controller（P0）：全系统唯一的「按键 → 语义动作」表 + 场景分发
 *
 * 设计原则（对应用户要求）：
 *   1. keylayout 只做**中性映射**（W/A/S/D → 方向键、G/ESC → BACK、H → HOME），场景语义全在应用层；
 *   2. 禁止用模拟触摸（keybridge 那套）实现按键，全部走 Android KeyEvent；
 *   3. 每个界面只声明「我支持哪些动作」，不再各自 switch KeyCode——改键只改这一张表。
 *
 * 场景说明（各场景用自己的 onAction 解释同一批动作）：
 *   · 桌面/书架/设置/文件：UP/DOWN 移动、LEFT/RIGHT 调值或左右移动、OK 进入、BACK 退一层
 *   · 阅读：LEFT/RIGHT 翻页、UP 目录、DOWN 阅读菜单、OK 菜单、BACK 第一次回目录第二次回书架
 *   · 弹窗/睡眠屏：UP/DOWN 选择、OK 确认、BACK 取消（睡眠屏任意键返回）
 */
/**
 * P61 定位：本类就是全系统的 Input 层 —— 所有物理按键/WASD 的唯一入口。
 * 职责：① keycode→中性动作（actionOf，含 WASD/CTRL_LEFT 兜底）；
 *       ② 框架控件键码翻译（asStandardKey，P13）；
 *       ③ 统一分发（dispatch → Host.onAction）。
 * 页面只实现 Host.onAction 响应语义动作，禁止自行解释 keycode
 * （P61 前的违规：PosterBrowseActivity 自写 switch，WASD 失灵——已迁移）。
 */
final class KeyRouter {

    static final int NONE = 0;
    static final int UP = 1;
    static final int DOWN = 2;
    static final int LEFT = 3;
    static final int RIGHT = 4;
    static final int OK = 5;
    static final int BACK = 6;
    static final int PAGE_UP = 7;
    static final int PAGE_DOWN = 8;
    static final int HOME = 9;

    /** 界面实现它，接收语义动作；返回 true 表示已消费 */
    interface Host {
        boolean onAction(int action);
    }

    private KeyRouter() {
    }

    /** 唯一的键 → 动作映射表（要改键位就改这里，并且只改这里） */
    static int actionOf(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_W:
                return UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_S:
                return DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_A:
            case KeyEvent.KEYCODE_CTRL_LEFT:
            case KeyEvent.KEYCODE_Z:                 // P73：蓝牙翻页器实测补映射
                // A 键在 keylayout(v2) 里被误映射成 CTRL_LEFT（应为 DPAD_LEFT，修它要 root），
                // 应用层先兜底：把 CTRL_LEFT 当 LEFT。副作用：真按 Ctrl 键也=左移，可接受。
                return LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_D:
            case KeyEvent.KEYCODE_X:                 // P73：蓝牙翻页器实测（良值 L1161 十字键）
                return RIGHT;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                return OK;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_G:
                return BACK;
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_VOLUME_UP:          // P70：蓝牙翻页器 iOS 模式（音量上键）
                return PAGE_UP;
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_VOLUME_DOWN:        // 蓝牙翻页器 iOS 模式（音量下键）
            case KeyEvent.KEYCODE_SPACE:
                return PAGE_DOWN;
            // P70：蓝牙翻页器媒体模式（部分遥控器的翻页发码）
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                return PAGE_DOWN;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                return PAGE_UP;
            case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_H:
                return HOME;
            default:
                return NONE;
        }
    }

    /**
     * 等价键 → **标准键码**（P13）
     *
     * 为什么需要它：列表/弹窗这些 Android 框架控件只认标准键码（DPAD_*、ENTER、BACK），
     * 我们自己的 onAction 那套只覆盖了自绘界面 —— 于是出现"WASD 在桌面/阅读能用，
     * 一到目录、菜单、详情弹窗就失灵"的现象。这里做一次翻译，
     * Activity 在 dispatchKeyEvent 里先过这张表，所有界面（含框架控件）就都通了。
     */
    static int asStandardKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_W:
                return KeyEvent.KEYCODE_DPAD_UP;
            case KeyEvent.KEYCODE_S:
                return KeyEvent.KEYCODE_DPAD_DOWN;
            case KeyEvent.KEYCODE_A:
            case KeyEvent.KEYCODE_CTRL_LEFT:
                return KeyEvent.KEYCODE_DPAD_LEFT;
            case KeyEvent.KEYCODE_D:
                return KeyEvent.KEYCODE_DPAD_RIGHT;
            case KeyEvent.KEYCODE_G:
            case KeyEvent.KEYCODE_ESCAPE:
                return KeyEvent.KEYCODE_BACK;
            case KeyEvent.KEYCODE_H:
                return KeyEvent.KEYCODE_HOME;
            case KeyEvent.KEYCODE_SPACE:
                return KeyEvent.KEYCODE_PAGE_DOWN;
            default:
                return keyCode;
        }
    }

    /** 分发：识别到动作就交给 Host，返回它是否消费 */
    static boolean dispatch(Host host, int keyCode) {
        int action = actionOf(keyCode);
        if (action == NONE || host == null) {
            return false;
        }
        return host.onAction(action);
    }

}
