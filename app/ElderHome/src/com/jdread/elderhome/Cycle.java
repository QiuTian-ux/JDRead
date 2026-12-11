package com.jdread.elderhome;

/**
 * 取模循环（P6）：一组候选值里就当前值往前/后挪一格。
 * 以前 ((idx + dir) % n + n) % n 这种写法散落在六七处，回绕与步长很容易写错，现在只留这里。
 */
final class Cycle {

    private Cycle() {
    }

    /** 候选值数组里从 cur 挪一档；cur 不在数组里就从头开始。dir = 0 等同于 +1 */
    static int next(int[] choices, int cur, int dir) {
        if (choices == null || choices.length == 0) {
            return cur;
        }
        int idx = ((indexOf(choices, cur) + ((dir == 0) ? 1 : dir)) % choices.length
                + choices.length) % choices.length;
        return choices[idx];
    }

    /** 当前值在候选数组里的下标（找不到返回 0）——用于取对应的名字数组 */
    static int indexOf(int[] choices, int cur) {
        if (choices == null) {
            return 0;
        }
        for (int i = 0; i < choices.length; i++) {
            if (choices[i] == cur) {
                return i;
            }
        }
        return 0;
    }

    /** 纯下标循环（数量固定、值不关心时用） */
    static int nextIndex(int cur, int dir, int count) {
        if (count <= 0) {
            return 0;
        }
        int step = (dir == 0) ? 1 : dir;
        return ((cur + step) % count + count) % count;
    }
}
