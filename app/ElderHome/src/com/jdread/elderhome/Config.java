package com.jdread.elderhome;

/**
 * P4：系统设置的读写入口 —— 实际存储在 /sdcard/.gdos/settings.json（见 Settings）。
 *
 * 历史：原来这里是 /sdcard/.gdos/config（key=value 每行一条），并且每读一个键都要把文件读一遍。
 * 现在它只是 Settings 的一层兼容外壳，调用方不用改；老 config 文件只在首次迁移时读一次，之后不再写。
 *
 * 目前用到的键：
 *   refresh_every  每翻多少页做一次全屏刷新（keybridge 也读这个键）
 *   font_size      阅读字号档位 1/2/3（自研阅读器用）
 *   light          前光亮度（0…max）
 *   （P34：sleep_style/sleep_pic 已随"睡眠屏→息屏图"功能删除而废弃）
 *   toast_ms       自研通知停留时长（800…5000）
 */
final class Config {

    /** 现在的设置文件（settings.json） */
    public static final String FILE = AppSettings.FILE;
    /** 老的 key=value 配置（只读一次用于迁移） */
    public static final String LEGACY_FILE = AppSettings.LEGACY_CONFIG;
    public static final String KEY_REFRESH_EVERY = "refresh_every";
    public static final String KEY_FONT_SIZE = "font_size";

    private Config() {
    }

    /**
     * 老键名 → 现在的键名。
     * P4 收敛存储时留下了 refresh_every / refreshEvery 两份同一个值（refresh_every 是 keybridge 时代的老键名），
     * 两处可能不同步；P6 当别名处理：读写都落到 refreshEvery 一个键上。
     * 注意 font_size 不能这么并 —— 它是「档位 1/2/3」，与 px 的 fontSize 语义不同。
     */
    private static String alias(String key) {
        if (KEY_REFRESH_EVERY.equals(key)) {
            return "refreshEvery";
        }
        return key;
    }

    static String get(String key, String def) {
        return AppSettings.get(alias(key), def);
    }

    static int getInt(String key, int def) {
        return AppSettings.getInt(alias(key), def);
    }

    static boolean put(String key, String value) {
        return AppSettings.put(alias(key), value);
    }
}
