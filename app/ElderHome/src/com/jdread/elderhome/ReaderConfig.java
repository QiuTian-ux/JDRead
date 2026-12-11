package com.jdread.elderhome;

import org.json.JSONObject;

/**
 * 阅读设置 + 阅读位置。
 *
 * P4：存储收敛成两个文件 ——
 *   · 全局设置 → /sdcard/.gdos/settings.json（见 Settings）
 *   · 本书设置与位置/读完状态 → /sdcard/.gdos/library.json 的 books[路径]（见 Library）
 * 老的 /sdcard/.gdos/reader_config.json 只在首次迁移时读一次，之后不再写（文件留着可回退）。
 *
 * 规则：
 *   · global      = 新书的默认设置
 *   · books[path] = 这本书自己的设置 + 阅读位置（字符偏移，不是页号 —— 改字号/行距不会错页）
 *   · 生效范围＝所有书时，改设置同时写全局；＝仅本书时只写 books[path].settings
 *   · 老版本存的 marginX/marginY 是像素，读的时候自动换算成百分比并丢弃旧键
 */
final class ReaderConfig {

    /** 全局设置文件（P4 起） */
    static final String FILE = AppSettings.FILE;
    /** 老的阅读配置（只读一次用于迁移） */
    static final String LEGACY_FILE = AppSettings.LEGACY_READER;

    // ---- 默认值 ----
    static final int DEF_FONT = 34;
    static final float DEF_LINE = 1.5f;
    static final float DEF_LETTER = 1.00f;
    // P3：边距改成「屏幕百分比」（旧配置里的 px 会被自动迁移，见 load/applyJson）
    static final int DEF_MARGIN_X = 4;         // 屏宽百分比
    static final int DEF_MARGIN_Y = 3;         // 屏高百分比
    static final int LEGACY_W = 1072;          // 老 px 配置是按这块屏调的，迁移时用来换算
    static final int LEGACY_H = 1448;
    static final float DEF_PARA_SPACE = 0.6f;  // 段间距 = 字号的多少倍（0 = 不留空）
    static final float DEF_INDENT_CHARS = 2f;  // 首行缩进两字
    static final int DEF_TYPEFACE = 1;         // 默认就用宋体（长文阅读更像专业阅读器）
    // ---- Kindle（KPW4）排版预设 ----
    // 照着 Paperwhite 4 的阅读质感定的一套值：300ppi 上约 10pt 正文、标准行距 1.5、
    // 中文小说不留段间距（用首行缩进 2 字）、左右留白 6%、上下 4%、正文用宋体。
    static final int KINDLE_FONT = 44;         // P25：46→44。用户建议 42–44px（"对中文宋体偏松"），
                                               // 配合行距 1.5（行高 66px）→ 每页由 16 行增到 17 行
    static final float KINDLE_LINE = 1.5f;     // P23：1.7→1.5。1.7 时行高 78px，在"普通 4%/5% 边距"下每页最多 15 行，
                                               // 达不到用户要求的 16–20 行；1.5 → 行高 69px → 实测每页 16 行 ✓
    static final float KINDLE_PARA = 0.5f;     // P22：段距 0.25→0.5。0.25 时段间只多 12px（≈0.15 行），
                                               // 正文看起来像"连续文本流"、段落区分不出来；0.5 约 23px 才有书的段落感
                                               // 代价：每页少 1 行（15→14），换取段落视觉区分（用户明确要"段落之间保持视觉区分"）
    static final int KINDLE_MARGIN_X = 6;
    static final int KINDLE_MARGIN_Y = 5;      // 上下留白 5%（P19：实测 3% 时顶部明显比底部紧，与 Kindle 观感不符）
    static final int KINDLE_TYPEFACE = 1;      // 方正新书宋（设备自带）
    static final String KEY_KINDLE = "kindle";
    static final String KEY_BREAK_CHAPTER = "chapter_new_page";  // 章首另起一页（关掉则连续排、页页排满）
    static final String KEY_WEIGHT = "weight";          // 字重（笔画粗细）0…4，仿 Kindle 的 5 档粗细
    static final String KEY_LETTER_SPACE = "letter_space";  // 字间距（每字额外加多少 px）0…3
    static final String KEY_TOC_AUTO = "toc_auto";      // 目录层级自动适配

    /** 5 档字重（仿 KPW4 的"粗细"）：值 = 描边宽度 px（0 = 常规） */
    static final float[] WEIGHT_STROKE = new float[] { 0.0f, 0.35f, 0.6f, 0.9f, 1.3f };
    static final String[] WEIGHT_NAMES = new String[] {
            "常规（最细）", "微粗（推荐）", "偏粗", "中粗", "很粗" };
    static final int WEIGHT_COUNT = 5;
    static final String KEY_IMMERSIVE = "auto_immersive";   // 翻 N 页自动隐藏界面
    static final int IMMERSIVE_PAGES = 5;

    static final int TYPEFACE_COUNT = 4;
    static final String[] TYPEFACE_NAMES = new String[] {
            "系统默认", "方正新书宋", "衬线（Droid Serif）", "等宽（Droid Sans Mono）" };
    static final String[] TYPEFACE_FILES = new String[] { null,
            "/system/fonts/FZNewShuSong_GB18030-Z10.ttf",
            "/system/fonts/DroidSerif-Regular.ttf",
            "/system/fonts/DroidSansMono.ttf" };
    static final String[] CONTRAST_NAMES = new String[] { "正常（纯黑）", "柔和（深灰）", "淡（浅灰）" };
    static final String[] TOC_LEVEL_NAMES = new String[] { "全部（卷/章/节）", "仅卷与章", "仅章" };

    static String typefaceName(int i) {
        return FontStore.name(i);
    }

    static String contrastName(int i) {
        return CONTRAST_NAMES[Math.max(0, Math.min(2, i))];
    }

    static String tocLevelName(int i) {
        return TOC_LEVEL_NAMES[Math.max(0, Math.min(2, i))];
    }

    static final boolean DEF_BOLD = false;
    static final boolean DEF_SMOOTH = true;
    static final int DEF_CONTRAST = 0;        // 0 正常 / 1 柔和 / 2 淡
    static final int DEF_ORIENT = 0;          // 0 竖屏 / 1 横屏
    static final int DEF_REFRESH = 15;

    // ---- 取值范围（防脏数据把界面搞坏）----
    static final int MIN_FONT = 20;
    static final int MAX_FONT = 72;
    static final float MIN_LINE = 1.00f;
    static final float MAX_LINE = 2.20f;
    static final float MIN_LETTER = 0.90f;
    static final float MAX_LETTER = 1.40f;
    static final int MAX_MARGIN_PCT = 20;      // 边距上限：屏宽/屏高的 20%
    static final int MIN_REFRESH = 1;
    static final int MAX_REFRESH = 200;
    static final float MIN_PARA_SPACE = 0.0f;
    static final float MAX_PARA_SPACE = 2.0f;

    int fontSize = DEF_FONT;
    float lineSpacing = DEF_LINE;
    float letterScale = DEF_LETTER;
    int marginX = DEF_MARGIN_X;      // 左右边距：屏宽百分比
    int marginY = DEF_MARGIN_Y;      // 上下边距：屏高百分比
    int marginXPx = 0;               // 老配置遗留的像素值（>0 时优先按 px 渲染，改一次设置即被百分比取代）
    int marginYPx = 0;
    float paraSpace = DEF_PARA_SPACE;   // 段间距（字号倍数）
    boolean indent = true;              // 首行缩进两字
    int typeface = DEF_TYPEFACE;        // 0 系统默认 / 1 方正新书宋 / 2 衬线 / 3 等宽
    int tocLevel = 0;                   // 目录层级显示：0 全部 / 1 仅卷与章 / 2 仅章
    boolean bold = DEF_BOLD;
    boolean smooth = DEF_SMOOTH;
    int contrast = DEF_CONTRAST;
    int orientation = DEF_ORIENT;
    int refreshEvery = DEF_REFRESH;
    boolean scopeAll = true;      // 设置生效范围：true=所有书，false=仅本书
    int offset = -1;              // 本书阅读位置（字符偏移），-1 = 没有记录
    boolean finished = false;     // 这本书读完过（阶段 3 用）
    long finishedAt = 0;          // 读完时间
    boolean loaded = false;       // 已经有过配置（首次运行要跟老的三档字号对齐）
    boolean kindle = true;        // P9：Kindle 质感模式（默认常开；章首留白/整屏刷新/精简页脚/进度条）
    boolean immersive = true;     // P10：翻满 IMMERSIVE_PAGES 页后自动隐藏顶栏/页脚（只留正文）
    boolean breakChapter = true;  // 章首另起一页（Kindle 的做法；关掉后章节连排、每页排满）
    int weight = 1;               // 字重（笔画粗细）0…4；墨水屏上微粗一点更好读
    int letterSpace = 1;          // 字间距：每个字额外加几 px（中文挤在一起不好看）
    boolean tocAuto = true;       // 目录层级自动适配（层级乱的书自动收敛）

    /** 读取：settings.json 的全局设置，再用 library.json 里这本书的设置覆盖 */
    static ReaderConfig load(String path) {
        ReaderConfig c = new ReaderConfig();
        AppSettings.ensureMigrated();
        Library.ensureMigrated();
        c.loaded = AppSettings.has("fontSize") || AppSettings.has("refreshEvery")
                || AppSettings.has("font_size") || AppSettings.has("refresh_every");
        c.fontSize = AppSettings.getInt("fontSize", c.fontSize);
        c.lineSpacing = AppSettings.getFloat("lineSpacing", c.lineSpacing);
        c.letterScale = AppSettings.getFloat("letterScale", c.letterScale);
        c.paraSpace = AppSettings.getFloat("paraSpace", c.paraSpace);
        c.indent = AppSettings.getBool("indent", c.indent);
        c.typeface = AppSettings.getInt("typeface", c.typeface);
        c.tocLevel = AppSettings.getInt("tocLevel", c.tocLevel);
        c.bold = AppSettings.getBool("bold", c.bold);
        c.smooth = AppSettings.getBool("smooth", c.smooth);
        c.contrast = AppSettings.getInt("contrast", c.contrast);
        c.orientation = AppSettings.getInt("orientation", c.orientation);
        c.refreshEvery = AppSettings.getInt("refreshEvery", c.refreshEvery);
        c.kindle = AppSettings.getBool(KEY_KINDLE, true);      // 默认就是 Kindle 质感
        c.immersive = AppSettings.getBool(KEY_IMMERSIVE, c.immersive);
        c.breakChapter = AppSettings.getBool(KEY_BREAK_CHAPTER, c.breakChapter);
        c.weight = AppSettings.getInt(KEY_WEIGHT, c.weight);
        c.letterSpace = AppSettings.getInt(KEY_LETTER_SPACE, c.letterSpace);
        c.tocAuto = AppSettings.getBool(KEY_TOC_AUTO, c.tocAuto);
        c.marginX = AppSettings.getInt("marginXPct", c.marginX);
        c.marginY = AppSettings.getInt("marginYPct", c.marginY);
        if (AppSettings.has("marginX")) {
            // 老 px 值（迁移带过来的）：换算成百分比，同时留着 px 精值保证观感不变
            c.marginXPx = Math.max(0, AppSettings.getInt("marginX", 0));
            c.marginX = Math.max(0, Math.round(c.marginXPx * 100f / LEGACY_W));
        }
        if (AppSettings.has("marginY")) {
            c.marginYPx = Math.max(0, AppSettings.getInt("marginY", 0));
            c.marginY = Math.max(0, Math.round(c.marginYPx * 100f / LEGACY_H));
        }
        if (path != null) {
            JSONObject b = Library.book(path);
            if (b != null) {
                applyJson(c, b.optJSONObject("settings"));   // 仅本书模式下写过的整套值
                if (b.has("offset")) {
                    c.offset = b.optInt("offset", c.offset);
                }
                if (b.has("finished")) {
                    c.finished = b.optBoolean("finished", false);
                }
                if (b.has("finishedAt")) {
                    c.finishedAt = b.optLong("finishedAt", 0);
                }
            }
        }
        c.clamp();
        return c;
    }

    /** 保存：全局设置（仅在生效范围＝所有书时更新）+ 本书位置/读完状态（+ 仅本书模式下的本书设置） */
    static void save(ReaderConfig c, String path) {
        c.clamp();
        if (c.scopeAll) {
            AppSettings.putInt("fontSize", c.fontSize);
            AppSettings.putFloat("lineSpacing", (float) round2(c.lineSpacing));
            AppSettings.putFloat("letterScale", (float) round2(c.letterScale));
            AppSettings.putInt("marginXPct", c.marginX);
            AppSettings.putInt("marginYPct", c.marginY);
            AppSettings.putFloat("paraSpace", (float) round2(c.paraSpace));
            AppSettings.putBool("indent", c.indent);
            AppSettings.putInt("typeface", c.typeface);
            AppSettings.putInt("tocLevel", c.tocLevel);
            AppSettings.putBool("bold", c.bold);
            AppSettings.putBool("smooth", c.smooth);
            AppSettings.putInt("contrast", c.contrast);
            AppSettings.putInt("orientation", c.orientation);
            AppSettings.putInt("refreshEvery", c.refreshEvery);
        }
        if (path != null) {
            Library.update(path, 0, c.offset, -1, -1, c.finished);
            if (c.finished && c.finishedAt > 0) {
                JSONObject b = Library.book(path);
                if (b == null) {
                    b = new JSONObject();
                }
                try {
                    b.put("finishedAt", c.finishedAt);
                    Library.putBook(path, b);
                } catch (Throwable t) {
                    // ignore
                }
            }
            if (!c.scopeAll) {
                Library.putSettings(path, settingsJson(c));
            }
        }
        // P6：刷新间隔只有一个键（refreshEvery）；老的 refresh_every 已被 Config 当别名，顺手清掉残留
        AppSettings.remove("refresh_every");
        if (c.scopeAll) {
            AppSettings.put(Config.KEY_FONT_SIZE, String.valueOf(tierOf(c.fontSize)));
        }
    }

    /** 与老配置（Config.font_size 三档）互相兼容：1=小 2=中 3=大 */
    static int fontForTier(int tier) {
        if (tier <= 1) {
            return 28;
        }
        if (tier >= 3) {
            return 40;
        }
        return DEF_FONT;
    }

    static int tierOf(int fontSize) {
        if (fontSize <= 30) {
            return 1;
        }
        if (fontSize >= 38) {
            return 3;
        }
        return 2;
    }

    // ---- P6：改一行设置的唯一算法（阅读器设置页与桌面设置页共用，别再各写一份）----
    static final String K_FONT = "font";
    static final String K_LINE = "line";
    static final String K_LETTER = "letter";
    static final String K_MARGIN_X = "marginX";
    static final String K_MARGIN_Y = "marginY";
    static final String K_PARA_SPACE = "paraSpace";
    static final String K_INDENT = "indent";
    static final String K_TYPEFACE = "typeface";
    static final String K_CONTRAST = "contrast";
    static final String K_SMOOTH = "smooth";

    /**
     * 改一行设置：dir = -1 左 / 1 右 / 0 确定（等同 +1）。
     * 数值按各自步长增减并夹在范围内，枚举取模循环，开关取反。
     */
    static void adjust(ReaderConfig c, String what, int dir) {
        if (c == null || what == null) {
            return;
        }
        int step = (dir == 0) ? 1 : dir;
        if (K_FONT.equals(what)) {
            c.fontSize = Math.max(MIN_FONT, Math.min(MAX_FONT, c.fontSize + step * 2));
        } else if (K_LINE.equals(what)) {
            c.lineSpacing = Math.max(MIN_LINE, Math.min(MAX_LINE, c.lineSpacing + step * 0.05f));
        } else if (K_LETTER.equals(what)) {
            c.letterScale = Math.max(MIN_LETTER, Math.min(MAX_LETTER, c.letterScale + step * 0.05f));
        } else if (K_MARGIN_X.equals(what)) {
            c.marginX = Math.max(0, Math.min(MAX_MARGIN_PCT, c.marginX + step));
            c.marginXPx = 0;      // 用百分比调过之后就不再吃老配置的 px 值
        } else if (K_MARGIN_Y.equals(what)) {
            c.marginY = Math.max(0, Math.min(MAX_MARGIN_PCT, c.marginY + step));
            c.marginYPx = 0;
        } else if (K_PARA_SPACE.equals(what)) {
            c.paraSpace = Math.max(MIN_PARA_SPACE,
                    Math.min(MAX_PARA_SPACE, c.paraSpace + step * 0.1f));
        } else if (K_INDENT.equals(what)) {
            c.indent = !c.indent;
        } else if (K_TYPEFACE.equals(what)) {
            c.typeface = wrap(c.typeface + step, FontStore.count());
        } else if (K_CONTRAST.equals(what)) {
            c.contrast = wrap(c.contrast + step, 3);
        } else if (K_SMOOTH.equals(what)) {
            c.smooth = !c.smooth;
        }
    }

    /** 套用 Kindle 排版（只动排版相关，不碰刷新间隔/方向/提示时长这些） */
    static void applyKindle(ReaderConfig c) {
        if (c == null) {
            return;
        }
        c.fontSize = KINDLE_FONT;
        c.lineSpacing = KINDLE_LINE;
        c.paraSpace = KINDLE_PARA;
        c.indent = true;
        c.marginX = KINDLE_MARGIN_X;
        c.marginY = KINDLE_MARGIN_Y;
        c.marginXPx = 0;
        c.marginYPx = 0;
        c.typeface = KINDLE_TYPEFACE;
        c.bold = false;
        c.smooth = true;
        c.contrast = 0;
        c.weight = 1;          // 微粗：墨水屏上比"常规"清楚
        c.letterSpace = 0;     // P19：字间距改回 0 —— 1px 的实现靠"整体拉伸 2%"，
                               // 会把全角标点一起拉宽、标点前后出现空隙，反而不像书（见 分析-阶段34）
        c.kindle = true;
    }

    /** 当前排版是不是 Kindle 那一套（设置行用来显示"已套用"） */
    static boolean isKindleLayout(ReaderConfig c) {
        return c != null && c.kindle
                && c.fontSize == KINDLE_FONT
                && Math.abs(c.lineSpacing - KINDLE_LINE) < 0.011f
                && Math.abs(c.paraSpace - KINDLE_PARA) < 0.011f
                && c.indent
                && c.marginX == KINDLE_MARGIN_X
                && c.marginY == KINDLE_MARGIN_Y
                && c.typeface == KINDLE_TYPEFACE;
    }

    /** 取模循环（-1 也能正确回绕） */
    static int wrap(int value, int count) {
        if (count <= 0) {
            return 0;
        }
        return ((value % count) + count) % count;
    }

    /** 左右边距的实际像素：老 px 配置优先，否则 = 屏宽 × 百分比 */
    int padXpx(int screenW) {
        if (marginXPx > 0) {
            return marginXPx;
        }
        return Math.max(0, Math.round(Math.max(0, screenW) * marginX / 100f));
    }

    /** 上下边距的实际像素：老 px 配置优先，否则 = 屏高 × 百分比 */
    int padYpx(int screenH) {
        if (marginYPx > 0) {
            return marginYPx;
        }
        return Math.max(0, Math.round(Math.max(0, screenH) * marginY / 100f));
    }

    /** 段间距像素 = 字号 × 倍数 */
    int paraGapPx() {
        return Math.max(0, Math.round(fontSize * paraSpace));
    }

    /** 首行缩进像素 = 字号 × 缩进字数（关闭时 0） */
    int indentPx() {
        if (!indent) {
            return 0;
        }
        return Math.max(0, Math.round(fontSize * DEF_INDENT_CHARS));
    }

    // ---------------- 内部 ----------------

    /** 只含设置键（不含位置），用于写入 library.json 的 books[path].settings */
    private static JSONObject settingsJson(ReaderConfig c) {
        JSONObject o = new JSONObject();
        try {
            o.put("fontSize", c.fontSize);
            o.put("lineSpacing", round2(c.lineSpacing));
            o.put("letterScale", round2(c.letterScale));
            o.put(KEY_KINDLE, c.kindle);
            o.put(KEY_IMMERSIVE, c.immersive);
            o.put(KEY_BREAK_CHAPTER, c.breakChapter);
            o.put(KEY_WEIGHT, c.weight);
            o.put(KEY_LETTER_SPACE, c.letterSpace);
            o.put(KEY_TOC_AUTO, c.tocAuto);
            o.put("marginXPct", c.marginX);
            o.put("marginYPct", c.marginY);
            o.put("paraSpace", round2(c.paraSpace));
            o.put("indent", c.indent);
            o.put("typeface", c.typeface);
            o.put("tocLevel", c.tocLevel);
            o.put("bold", c.bold);
            o.put("smooth", c.smooth);
            o.put("contrast", c.contrast);
            o.put("orientation", c.orientation);
            o.put("refreshEvery", c.refreshEvery);
        } catch (Throwable t) {
            // ignore
        }
        return o;
    }

    private static double round2(float v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static void applyJson(ReaderConfig c, JSONObject o) {
        if (o == null) {
            return;
        }
        c.fontSize = o.optInt("fontSize", c.fontSize);
        c.lineSpacing = (float) o.optDouble("lineSpacing", c.lineSpacing);
        c.letterScale = (float) o.optDouble("letterScale", c.letterScale);
        if (o.has("marginXPct")) {
            c.marginX = o.optInt("marginXPct", c.marginX);
            c.marginXPx = 0;
        } else if (o.has("marginX")) {
            c.marginXPx = Math.max(0, o.optInt("marginX", 0));
            c.marginX = Math.max(0, Math.round(c.marginXPx * 100f / LEGACY_W));
        }
        if (o.has("marginYPct")) {
            c.marginY = o.optInt("marginYPct", c.marginY);
            c.marginYPx = 0;
        } else if (o.has("marginY")) {
            c.marginYPx = Math.max(0, o.optInt("marginY", 0));
            c.marginY = Math.max(0, Math.round(c.marginYPx * 100f / LEGACY_H));
        }
        c.paraSpace = (float) o.optDouble("paraSpace", c.paraSpace);
        c.indent = o.optBoolean("indent", c.indent);
        c.typeface = o.optInt("typeface", c.typeface);
        c.tocLevel = o.optInt("tocLevel", c.tocLevel);
        c.bold = o.optBoolean("bold", c.bold);
        c.smooth = o.optBoolean("smooth", c.smooth);
        c.contrast = o.optInt("contrast", c.contrast);
        c.orientation = o.optInt("orientation", c.orientation);
        c.refreshEvery = o.optInt("refreshEvery", c.refreshEvery);
        if (o.has("offset")) {
            c.offset = o.optInt("offset", -1);
        }
        if (o.has("finished")) {
            c.finished = o.optBoolean("finished", false);
        }
        if (o.has("finishedAt")) {
            c.finishedAt = o.optLong("finishedAt", 0);
        }
    }

    private void clamp() {
        fontSize = Math.max(MIN_FONT, Math.min(MAX_FONT, fontSize));
        lineSpacing = Math.max(MIN_LINE, Math.min(MAX_LINE, lineSpacing));
        letterScale = Math.max(MIN_LETTER, Math.min(MAX_LETTER, letterScale));
        marginX = Math.max(0, Math.min(MAX_MARGIN_PCT, marginX));
        marginY = Math.max(0, Math.min(MAX_MARGIN_PCT, marginY));
        paraSpace = Math.max(MIN_PARA_SPACE, Math.min(MAX_PARA_SPACE, paraSpace));
        typeface = Math.max(0, Math.min(FontStore.count() - 1, typeface));
        tocLevel = Math.max(0, Math.min(2, tocLevel));
        contrast = Math.max(0, Math.min(2, contrast));
        orientation = Math.max(0, Math.min(1, orientation));
        refreshEvery = Math.max(MIN_REFRESH, Math.min(MAX_REFRESH, refreshEvery));
    }
}
