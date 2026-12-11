/*
 * 正文阅读器（自研）。
 *
 * 三层结构：
 *   ① 界面：标题栏 / ReaderView（自绘正文）/ 状态栏 + 四个覆盖层（菜单·目录·阅读设置·读完页），
 *      全部叠在同一个 FrameLayout 里，切换时用 hideAllLayers() 显式隐藏；
 *   ② 内容源：TXT（TxtText + TxtToc）/ EPUB（EpubBook）/ CBZ（CbzBook），
 *      三种格式对上层只暴露「拼合正文 String + 全局字符偏移 + List<TxtToc.Entry> 目录」；
 *   ③ 位置：只存字符偏移（CBZ 存图片序号），翻页/改设置/跳章全部围绕偏移走。
 *
 * 分页纪律（P7 定案，改分页务必遵守）：
 *   · pageStarts 只有主线程能直接增删；后台线程算自己的临时表，算完整表 clear+addAll 发布；
 *   · pageForOffset 先二分，超出已知范围最多补算 MAX_SYNC_PAGES 页，其余交后台（否则远章跳转 ANR）；
 *   · 改字号/行距/尺寸时 paginationGen++，后台结果代数不符直接丢弃；
 *   · ensureLayout 单页切片上限 MAX_PAGE_CHARS，防御页首表被写坏时拿整本书去排版。
 *
 * 注：本文件由 CFR 反编译恢复（2026-09-30 误覆盖事故），结构与行为与原版一致，局部变量名/注释已人工归位。
 */
package com.jdread.elderhome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Layout;
import android.text.SpannableString;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.AlignmentSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.ReplacementSpan;
import android.text.style.StyleSpan;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;
import com.jdread.elderhome.BookState;
import com.jdread.elderhome.CbzBook;
import com.jdread.elderhome.Config;
import com.jdread.elderhome.Cycle;
import com.jdread.elderhome.EinkToast;
import com.jdread.elderhome.EpubBook;
import com.jdread.elderhome.HomeActivity;
import com.jdread.elderhome.KeyRouter;
import com.jdread.elderhome.ReaderConfig;
import com.jdread.elderhome.RefreshController;
import com.jdread.elderhome.RowAdapter;
import com.jdread.elderhome.TxtText;
import com.jdread.elderhome.TxtToc;
import com.jdread.elderhome.Ui;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class TextReaderActivity
extends Activity
implements KeyRouter.Host {
    public static final String EXTRA_PATH = "path";
    private static final String PROGRESS_FILE = "/sdcard/.gdos/reading.txt";
    private String path = "";
    private String bookName = "";
    private String text = "";
    private ReaderConfig cfg;
    private int padX = 24;
    /** P23 版心：上下边距**分开**（普通 顶4%/底5%、沉浸 顶3%/底3.5%），不再对称留白 */
    private int padTop = 24;
    private int padBottom = 24;
    /** P22：排版调试模式（`settings.json` 里 `paging_debug=1` 打开），在屏幕上直接显示分页信息 */
    private boolean debugOverlay = false;
    private String debugInfo = null;
    private TextView titleBar;
    private TextView statusBar;
    private ReaderView readerView;
    private final List<Integer> pageStarts = new ArrayList<Integer>();
    private int page = 0;
    private StaticLayout pageLayout;
    private String pageSlice = "";
    private int pageEnd = 0;
    private int lastWidth = 0;
    private int lastHeight = 0;
    private android.view.View kindleBar;      // P9：Kindle 式进度条
    private boolean immersive = false;        // P10：沉浸模式（隐藏界面只留正文）
    private Paint imagePaintCache;             // 漫画页画笔（过滤+抗锯齿+抖动）
    private boolean markMode = false;          // P11：高光标记模式
    private int markStart = -1;                // 标记光标（字符偏移）
    // P56：字级标注 —— markCaret=光标（待标字符）；markStart>=0 表示起点已定（区间 start..caret 实时预览）
    private int markCaret = -1;
    private final android.os.Handler markHandler = new android.os.Handler();
    private final Runnable markTimeout = new Runnable() {
        public void run() {
            if (TextReaderActivity.this.markMode) {
                TextReaderActivity.this.exitMarkMode();
                TextReaderActivity.this.toastText("标注超时退出");
            }
        }
    };
    // P64：Canvas 逐字绘制的 glyph 布局缓存（按 pageSlice 内偏移索引）——
    // 高光矩形/预览/光标**完全复用**这份实际绘制数据（禁止按字号/字符数重算）。
    private float[] glyphLeft;              // 每字符实际绘制左缘 x（含缩进/均摊/标点微调）
    private float[] glyphAdv;               // 每字符实际 advance
    private StaticLayout glyphLayout;       // 缓存对应的 layout（换页/重排即失效）
    private java.util.List<Selection> highlights = new java.util.ArrayList<Selection>();  // 本书高光选区（字符级 start/end + 样式）

    // ================= P77：绘制内核改造（每项都由 Perf 的开关门控，见 Perf.java）=================
    // 设计：所有"改行为"的优化默认关；下面这些全字段复用/缓存只在对应开关为真时启用，
    // 开关为假时代码走**与改造前逐行等价的旧路径**，便于真机上逐项 A/B。
    /** FASTDRAW：onDraw 路径复用的画笔（改造前每帧 new Paint） */
    private Paint hlLinePaint;                 // 铅笔线画笔
    private Paint hlMarkerPaint;               // 荧光笔画笔
    private Paint hlNotePaint;                 // 批注竖条画笔
    private Paint markPreviewPaint;            // 标注预览虚线画笔
    private Paint markCaretPaint;              // 标记光标画笔
    private android.graphics.DashPathEffect markPreviewDash;   // 预览虚线（改造前每帧 new）
    private final android.graphics.RectF caretRect = new android.graphics.RectF();   // 光标框（复用）
    private final android.graphics.RectF noteRect = new android.graphics.RectF();    // 批注竖条（复用）
    /** FASTDRAW：drawGroupLines 复用画笔（改造前每行都 newPaint()） */
    private TextPaint groupPaint;
    private String groupPaintKey;
    /** FASTDRAW：逐行绘制复用缓冲（改造前每行 new float[]/boolean[]） */
    private float[] gTextWidths = new float[0];
    private boolean[] gStretch = new boolean[0];
    /** FASTDRAW：高光矩形复用（改造前每帧 new ArrayList + 每个矩形 new RectF） */
    private final java.util.ArrayList<android.graphics.RectF> rectOut = new java.util.ArrayList<android.graphics.RectF>();
    private final java.util.ArrayList<android.graphics.RectF> rectPool = new java.util.ArrayList<android.graphics.RectF>();
    private int rectPoolUsed = 0;
    /** DIRTY：局部失效矩形（复用，避免每页 new Rect） */
    private final android.graphics.Rect dirtyRect = new android.graphics.Rect();
    /** LAYCACHE：最近 4 个 StaticLayout 复用缓存（key = 页首偏移|页尾偏移|版面指纹|代数） */
    private static final int LAY_CACHE_MAX = 4;
    private final String[] layKeys = new String[LAY_CACHE_MAX];
    private final StaticLayout[] layLayouts = new StaticLayout[LAY_CACHE_MAX];
    private final long[] layTouched = new long[LAY_CACHE_MAX];
    private long layClock = 0L;

    private int tocAutoMax = 3;                // 目录自动适配后的最大层级
    private int turnsSinceChrome = 0;         // 距上次"有界面"翻了多少页
    private boolean paginationReady = false;
    /** P16：后台一次只预取这么多页（读多少算多少，不再整本算） */
    private static final int LOOKAHEAD_PAGES = 40;
    // P26：页首/页尾标点禁则已彻底移除（策略定案：正文连续性 > 填充率 > 标点避让）。
    // 历史演变：P19 回退≤3字 → P21 收到1字 → P24 加"半行规则"（实测触发 0 次）→ P26 删除。
    // 页内断行交给 StaticLayout（ICU/UAX#14），与 Kindle 行为一致；页边界不做任何回退。
    private volatile int pageW = 0;
    private volatile int pageH = 0;
    private volatile boolean bgPaging = false;
    private int paginationGen = 0;
    /** 主线程允许同步补算的**页数**上限（不是迭代次数！每次 ensurePageStarts 会补 2 页） */
    private static final int MAX_SYNC_PAGES = 20;
    /**
     * 单页切片上限（P24）。
     * 老值 200000 只是"防御页首表被写坏时拿整本书去排版"，但 20 万字的 buildLayout 仍然要几秒
     * —— 实测 ANR 现场就死在这里：`prevPage → ensureLayout → buildLayout`。
     * 正常一页 250–400 字，所以 4000 字（≈十几页）已经是非常宽松的上限；
     * 真出现大间隔说明页首表有"洞"（远章跳转/锚点留下的），此时宁可把这一页切短，
     * 也绝不让主线程去做巨型布局（见 {@link #ensureLayout} 里的"补洞"逻辑）。
     */
    private static final int MAX_PAGE_CHARS = 4000;
    private boolean tocPrefetched = false;
    private boolean cbzMode = false;
    private CbzBook cbz;
    private int cbzIndex = 0;
    private final RefreshController refresher = new RefreshController();
    private static final int STATE_READING = 0;
    private static final int STATE_MENU = 1;
    private static final int STATE_TOC = 2;
    private static final int STATE_SETTINGS = 3;
    private static final int STATE_FINISHED = 4;
    private int state = 0;
    private boolean menuOpenedByBack = false;
    private long openedAt = 0L;
    private List<TxtToc.Entry> toc = new ArrayList<TxtToc.Entry>();
    private final List<Integer> tocShown = new ArrayList<Integer>();
    private final List<RowAdapter.Item> menuItems = new ArrayList<RowAdapter.Item>();
    private final List<RowAdapter.Item> tocItems = new ArrayList<RowAdapter.Item>();
    private final List<RowAdapter.Item> settingItems = new ArrayList<RowAdapter.Item>();
    private final List<RowAdapter.Item> finishedItems = new ArrayList<RowAdapter.Item>();
    private ListView menuList;
    private ListView tocList;
    private ListView settingList;
    private ListView finishedList;
    private RowAdapter menuAdapter;
    private RowAdapter tocAdapter;
    private RowAdapter settingAdapter;
    private RowAdapter finishedAdapter;
    private TextView menuTitle;
    private TextView tocTitle;
    private TextView settingTitle;
    private TextView finishedTitle;
    private TextView menuHint;
    private TextView tocHint;
    private TextView settingHint;
    private TextView finishedHint;
    private TextView menuCrumb;
    private TextView tocCrumb;
    private TextView settingCrumb;
    private TextView finishedCrumb;
    private TextView finishedBlurb;
    private LinearLayout menuBox;
    private LinearLayout tocBox;
    private LinearLayout settingBox;
    private LinearLayout finishedBox;
    private static final int[] REFRESH_CHOICES = new int[]{5, 10, 15, 20, 30, 50};
    private static final String[] CONTRAST_NAMES = new String[]{"正常（纯黑）", "柔和（深灰）", "淡（浅灰）"};
    private static final int[] CONTRAST_COLORS = new int[]{-16777216, -13619152, -10855846};
    /** 高光底色（浅灰，墨水屏上是 16 级灰里偏浅的一档，看着像"刷了一层淡墨"） */
    private static final int HIGHLIGHT_BG = 0xFFC4C4C4;   // 高光带底色（比字浅、比纸深，像马克笔）
    private static final float HIGHLIGHT_RADIUS = 7.0f;   // 圆角半径
    private static final float HIGHLIGHT_INSET = 3.0f;    // 上下左右内缩，避免糊到相邻行

    // P61：高光三模式（墨水屏适配，KOReader 式；替换 P55 的 5 样式）
    private static final int HL_PENCIL = 1;   // 铅笔线（1.5px 深灰细线，贴基线，微手绘抖动）
    private static final int HL_MARKER = 2;   // 灰度荧光笔（字符级灰带，罩住选中字符）
    private static final int HL_NOTE = 3;     // 批注（页边竖条标记，五键设备无文本输入，只做标记位）
    private static final String[] HL_STYLE_NAMES = { "", "铅笔线", "荧光笔", "批注" };
        /** st=HL_DARK 的高光区间——drawGroupLines 逐字换白用（drawHighlightBands 每帧重建） */
    private java.util.List<int[]> hlWhiteRanges = null;
    private static final int HIGHLIGHT_BORDER = 0xFF000000;
    private static final int ROW_FONT = 0;
    private static final int ROW_LINE = 1;
    private static final int ROW_LETTER = 2;
    private static final int ROW_MARGIN_X = 3;
    private static final int ROW_MARGIN_Y = 4;
    private static final int ROW_PARA_SPACE = 5;
    private static final int ROW_INDENT = 6;
    private static final int ROW_BOLD = 7;
    private static final int ROW_TYPEFACE = 8;
    private static final int ROW_SMOOTH = 9;
    private static final int ROW_CONTRAST = 10;
    private static final int ROW_ORIENT = 11;
    private static final int ROW_REFRESH = 12;
    private static final int ROW_SCOPE = 13;
    private static final int ROW_RESET = 14;
    /** 5 键操作：设置页末行固定是「← 返回阅读」（没有返回键也能退出；首行按「上」会绕到它） */
    private static final int ROW_KINDLE = 15;      // Kindle 质感（排版预设）
    private static final int ROW_IMMERSIVE = 16;   // 自动沉浸（翻 5 页隐藏界面）
    private static final int ROW_BREAK = 17;       // 章首另起一页
    private static final int ROW_WEIGHT = 18;      // 字重（笔画粗细，5 档）
    private static final int ROW_LETTERSPACE = 19;  // 字间距（每字多留几 px）
    private static final int ROW_TOCAUTO = 20;     // 目录层级自动适配
    private static final int ROW_BACK = 21;
    /** 字体名（内置 4 档 + 用户丢进 /sdcard/.gdos/fonts/ 的），由 FontStore 动态给出 */

    /**
     * 开书入口：先按扩展名选内容源（TXT / EPUB / CBZ），三种都产出「text + toc + 偏移语义」，
     * 然后搭界面（标题栏 / ReaderView / 状态栏 + 四个覆盖层），最后把分页交给 ReaderView.onSizeChanged。
     * 位置恢复用 cfg.offset（字符偏移；CBZ 是图片序号）。
     */
    protected void onCreate(Bundle bundle) {
        EpubBook epubBook;
        super.onCreate(bundle);
        Perf.ready();          // P77：读埋点/改造开关（任何异常都退化为默认值，绝不影响阅读）
        String string = this.path = this.getIntent() == null ? null : this.getIntent().getStringExtra(EXTRA_PATH);
        if (this.path == null || this.path.length() == 0) {
            this.finish();
            return;
        }
        this.bookName = new File(this.path).getName();
        this.cfg = ReaderConfig.load(this.path);
        if (!this.cfg.loaded) {
            this.cfg.fontSize = ReaderConfig.fontForTier(Config.getInt("font_size", 2));
            this.cfg.refreshEvery = Config.getInt("refresh_every", 15);
        }
        this.padX = this.cfg.padXpx(this.getResources().getDisplayMetrics().widthPixels);
        this.updateMargins(this.viewW(), this.viewH());
        this.debugOverlay = AppSettings.getInt("paging_debug", 0) == 1;
        this.applyOrientation();
        boolean bl = EpubBook.isEpub(this.path);
        if (CbzBook.isCbz(this.path)) {
            this.cbzMode = true;
            this.cbz = CbzBook.open(this.path);
            if (this.cbz == null || this.cbz.count() == 0) {
                this.text = "（这个 CBZ 里没有图片）";
            } else {
                this.text = "";
                this.toc = TextReaderActivity.imageToc(this.cbz);
                this.tocPrefetched = true;
                this.bookName = this.cbz.title;
                if (this.cfg.offset < 0) {
                    this.cfg.offset = 0;
                }
            }
        } else if (bl) {
            EpubBook eb = EpubBook.open(this.path);
            if (eb == null || eb.text == null || eb.text.length() == 0) {
                this.text = "（这本 EPUB 读不出内容：可能不是标准 EPUB，或者正文全是图片）";
            } else {
                this.text = normalizeParagraphs(eb.text);
                this.toc = eb.toc;
            this.tocAutoMax = this.computeAutoTocMax();
                if (eb.title != null && eb.title.length() > 0) {
                    this.bookName = eb.title;
                }
                this.tocPrefetched = true;
                if (eb.truncated) {
                    this.toastText("这本书很长，只打开了前面一部分");
                }
            }
        } else {
            this.text = normalizeParagraphs(TxtText.read(this.path));
            if (this.text == null || this.text.length() == 0) {
                this.text = "（这个文件读不出内容：可能是空文件或编码不支持）";
            } else if (TxtText.wasTruncated()) {
                this.toastText("这本书超过 8 兆，只打开了前面一部分");
            }
        }
        LinearLayout root = new LinearLayout((Context)this);
        root.setOrientation(1);
        root.setBackgroundColor(-1);
        this.titleBar = new TextView((Context)this);
        this.titleBar.setTextColor(-16777216);
        this.titleBar.setTextSize(12.0f);           // P26：顶栏再压（P25 14sp→12sp）
        this.titleBar.setPadding(this.padX, 3, this.padX, 1);
        root.addView((View)this.titleBar, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, -2));
        // Kindle 质感：底部一条细进度条（宽度 = 阅读百分比）
        this.kindleBar = new android.view.View((Context)this);
        this.kindleBar.setBackgroundColor(-16777216);
        this.kindleBar.setVisibility(8);

        this.readerView = new ReaderView((Context)this);
        root.addView(this.readerView, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, 0, 1.0f));
        this.statusBar = new TextView((Context)this);
        this.statusBar.setTextColor(-16777216);
        this.statusBar.setTextSize(11.0f);          // P26：页脚再压（P25 12sp→11sp）
        this.statusBar.setPadding(this.padX, 1, this.padX, 3);
        root.addView((View)this.statusBar, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, -2));
        root.addView(this.kindleBar, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(0, 3));
        FrameLayout frameLayout = new FrameLayout((Context)this);
        frameLayout.setBackgroundColor(-1);
        frameLayout.addView((View)root, (ViewGroup.LayoutParams)new FrameLayout.LayoutParams(-1, -1));
        this.menuBox = this.newBox();
        this.menuCrumb = Ui.crumb((Context)this, this.bookName + " › 阅读菜单");
        this.menuTitle = this.boxTitle(this.menuBox, this.menuCrumb, "阅读菜单");
        this.menuList = this.boxList(this.menuBox);
        this.menuHint = this.boxHint(this.menuBox, "上下选择 · 确定执行 · 返回键继续阅读");
        frameLayout.addView((View)this.menuBox, (ViewGroup.LayoutParams)this.layerParams());
        this.tocBox = this.newBox();
        this.tocCrumb = Ui.crumb((Context)this, this.bookName + " › 目录");
        this.tocTitle = this.boxTitle(this.tocBox, this.tocCrumb, "目录");
        this.tocList = this.boxList(this.tocBox);
        this.tocHint = this.boxHint(this.tocBox, "上下选择 · 确定跳转 · 返回键回菜单");
        frameLayout.addView((View)this.tocBox, (ViewGroup.LayoutParams)this.layerParams());
        this.settingBox = this.newBox();
        this.settingCrumb = Ui.crumb((Context)this, this.bookName + " › 阅读设置");
        this.settingTitle = this.boxTitle(this.settingBox, this.settingCrumb, "阅读设置");
        this.settingList = this.boxList(this.settingBox);
        this.settingHint = this.boxHint(this.settingBox, "上下选择 · 左右调值 · 确定切换 · 返回键保存并退出");
        frameLayout.addView((View)this.settingBox, (ViewGroup.LayoutParams)this.layerParams());
        this.finishedBox = this.newBox();
        this.finishedCrumb = Ui.crumb((Context)this, this.bookName + " › 已读完");
        this.finishedTitle = this.boxTitle(this.finishedBox, this.finishedCrumb, "读完了");
        this.finishedBlurb = Ui.tv((Context)this, "", 16, false);
        this.finishedBlurb.setSingleLine(false);
        this.finishedBlurb.setPadding(this.padX, 0, this.padX, Ui.dp((Context)this, 10));
        this.finishedBox.addView((View)this.finishedBlurb, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, -2));
        this.finishedList = this.boxList(this.finishedBox);
        this.finishedHint = this.boxHint(this.finishedBox, "上下选择 · 确定执行 · 返回键回书架");
        frameLayout.addView((View)this.finishedBox, (ViewGroup.LayoutParams)this.layerParams());
        this.setContentView((View)frameLayout);
        this.menuAdapter = new RowAdapter((Context)this);
        this.tocAdapter = new RowAdapter((Context)this);
        this.settingAdapter = new RowAdapter((Context)this);
        this.finishedAdapter = new RowAdapter((Context)this);
        this.menuList.setAdapter((ListAdapter)this.menuAdapter);
        this.tocList.setAdapter((ListAdapter)this.tocAdapter);
        this.settingList.setAdapter((ListAdapter)this.settingAdapter);
        this.finishedList.setAdapter((ListAdapter)this.finishedAdapter);
        this.openedAt = System.currentTimeMillis();
        this.turnsSinceChrome = 0;
        this.highlights = Library.highlights(this.path);   // 本书已有的高光
        this.pageStarts.clear();
        this.pageStarts.add(0);
        this.page = 0;
        this.updateBars();
        if (!this.tocPrefetched) {
            new Thread(new Runnable(){

                @Override
                public void run() {
                    final List<TxtToc.Entry> list = TxtToc.load(TextReaderActivity.this.path);
                    TextReaderActivity.this.runOnUiThread(new Runnable(){

                        @Override
                        public void run() {
                            TextReaderActivity.this.toc = list;
                            TextReaderActivity.this.statusBar.setText((CharSequence)TextReaderActivity.this.readerStatusText());
                        }
                    });
                }
            }).start();
        }
        RemoteMirror.attach(this);      // P80：USB 遥控用的远程镜像（界面一变就推一张小图给 PC）
    }

    /**
     * P3：边距按屏幕比例算（配置里存百分比，老配置的 px 优先，改一次设置就被百分比取代）。
     * 返回 true 表示边距变了 —— 这时即使尺寸没变也必须重新分页。
     */
    private boolean updateMargins(int n, int n2) {
        int n3 = this.cfg.padXpx(n);
        // P23 版心：上下分开算；P25 再收一档 + **修上下不对称**
        // 实测（44px/行距1.5）：顶部到正文首行墨迹 100px、正文末行到底 176px —— 底部松 76px，
        // 视觉上"正文偏上、下面空"。原因：底部天生还包含"字体下沿空隙 + 页脚栏 + 最后一行没排下的余量"。
        // 做法：把"顶部多给、底部少给"来抵消 —— 普通 顶4%/底3%、沉浸 顶3%/底2%（上下之和不变，正文量不损失）。
        float topPct = Math.max(0.5f, this.cfg.marginY - (this.immersive ? 2f : 1f));
        float botPct = Math.max(1f, this.cfg.marginY - (this.immersive ? 3f : 2f));
        int n4 = Math.max(0, Math.round(Math.max(0, n2) * topPct / 100f));
        int n5 = Math.max(0, Math.round(Math.max(0, n2) * botPct / 100f));
        // P56：用户指定绝对像素留白（margin_top_px/margin_bottom_px >0 时优先；扣掉顶栏/页脚栏高，
        // 即「屏幕顶到正文首行 = margin_top_px」「正文末行到屏幕底 = margin_bottom_px」）。
        int uTop = AppSettings.getInt("margin_top_px", 0);
        int uBot = AppSettings.getInt("margin_bottom_px", 0);
        if (uTop > 0 && this.titleBar != null && this.titleBar.getMeasuredHeight() > 0) {
            n4 = Math.max(0, uTop - this.titleBar.getMeasuredHeight());
        }
        if (uBot > 0 && this.statusBar != null && this.statusBar.getMeasuredHeight() > 0) {
            n5 = Math.max(0, uBot - this.statusBar.getMeasuredHeight());
        }
        boolean bl = n3 != this.padX || n4 != this.padTop || n5 != this.padBottom;
        this.padX = n3;
        this.padTop = n4;
        this.padBottom = n5;
        this.applyPaddings();
        return bl;
    }

    private void applyPaddings() {
        if (this.titleBar != null) {
            this.titleBar.setPadding(this.padX, 8, this.padX, 4);
        }
        if (this.statusBar != null) {
            this.statusBar.setPadding(this.padX, 4, this.padX, 8);
        }
        if (this.finishedBlurb != null) {
            this.finishedBlurb.setPadding(this.padX, 6, this.padX, 12);
        }
        if (this.menuTitle != null) {
            this.menuTitle.setPadding(this.padX, 12, this.padX, 6);
        }
        if (this.tocTitle != null) {
            this.tocTitle.setPadding(this.padX, 12, this.padX, 6);
        }
        if (this.settingTitle != null) {
            this.settingTitle.setPadding(this.padX, 12, this.padX, 6);
        }
        if (this.finishedTitle != null) {
            this.finishedTitle.setPadding(this.padX, 0, this.padX, Ui.dp((Context)this, 10));
        }
        if (this.menuCrumb != null) {
            this.menuCrumb.setPadding(this.padX, Ui.dp((Context)this, 10), this.padX, 0);
        }
        if (this.tocCrumb != null) {
            this.tocCrumb.setPadding(this.padX, Ui.dp((Context)this, 10), this.padX, 0);
        }
        if (this.settingCrumb != null) {
            this.settingCrumb.setPadding(this.padX, Ui.dp((Context)this, 10), this.padX, 0);
        }
        if (this.finishedCrumb != null) {
            this.finishedCrumb.setPadding(this.padX, Ui.dp((Context)this, 10), this.padX, 0);
        }
        if (this.menuHint != null) {
            this.menuHint.setPadding(this.padX, Ui.dp((Context)this, 10), this.padX, Ui.dp((Context)this, 12));
        }
        if (this.tocHint != null) {
            this.tocHint.setPadding(this.padX, Ui.dp((Context)this, 10), this.padX, Ui.dp((Context)this, 12));
        }
        if (this.settingHint != null) {
            this.settingHint.setPadding(this.padX, Ui.dp((Context)this, 10), this.padX, Ui.dp((Context)this, 12));
        }
        if (this.finishedHint != null) {
            this.finishedHint.setPadding(this.padX, Ui.dp((Context)this, 10), this.padX, Ui.dp((Context)this, 12));
        }
    }

    private LinearLayout newBox() {
        LinearLayout linearLayout = new LinearLayout((Context)this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(-1);
        linearLayout.setVisibility(8);
        return linearLayout;
    }

    private TextView boxTitle(LinearLayout linearLayout, TextView textView, String string) {
        textView.setPadding(this.padX, Ui.dp((Context)this, 10), this.padX, 0);
        linearLayout.addView((View)textView, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, -2));
        TextView textView2 = Ui.pageTitle((Context)this, string);
        textView2.setPadding(this.padX, 0, this.padX, Ui.dp((Context)this, 10));
        linearLayout.addView((View)textView2, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, -2));
        return textView2;
    }

    private TextView boxHint(LinearLayout linearLayout, String string) {
        TextView textView = Ui.hint((Context)this, string);
        textView.setGravity(3);
        textView.setPadding(this.padX, Ui.dp((Context)this, 10), this.padX, Ui.dp((Context)this, 12));
        linearLayout.addView((View)textView, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, -2));
        return textView;
    }

    private ListView boxList(LinearLayout linearLayout) {
        ListView listView = new ListView((Context)this);
        listView.setBackgroundColor(-1);
        listView.setDivider(null);
        listView.setDividerHeight(Ui.dp((Context)this, 8));
        linearLayout.addView((View)listView, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, 0, 1.0f));
        return listView;
    }

    private FrameLayout.LayoutParams layerParams() {
        return new FrameLayout.LayoutParams(-1, -1);
    }

    private Typeface typefaceFor() {
        // 字体交给 FontStore：内置 4 档 + /sdcard/.gdos/fonts/ 里丢进来的任意 ttf/otf
        return FontStore.typeface(this.cfg.typeface);
    }

    private TextPaint newPaint() {
        // smooth=1 时开 ANTI_ALIAS_FLAG；抖动跟随 smooth（P26）—— 抖动的本意是把 AA 的中间灰打散，
        // 关掉"平滑"时一并关掉抖动 → 纯二值化的字（更黑更脆），这是"宋体发灰"时的一个真 lever。
        TextPaint textPaint = new TextPaint(this.cfg.smooth ? 1 : 0);
        textPaint.setDither(this.cfg.smooth);
        textPaint.setColor(CONTRAST_COLORS[Math.max(0, Math.min(2, this.cfg.contrast))]);
        textPaint.setTextSize((float)this.cfg.fontSize);
        textPaint.setTypeface(this.typefaceFor());
        if (this.cfg.letterScale != 1.0f) {
            textPaint.setTextScaleX(this.cfg.letterScale);
        }
        // 字重（笔画粗细）：用 STROKE_AND_FILL + 描边宽度模拟 Kindle 的 5 档粗细。
        // 描边不改字宽，所以不会影响分页；墨水屏上"微粗"比"常规"清楚很多。
        int wi = Math.max(0, Math.min(ReaderConfig.WEIGHT_COUNT - 1, this.cfg.weight));
        float stroke = ReaderConfig.WEIGHT_STROKE[wi];
        if (stroke > 0.01f) {
            textPaint.setStyle(android.graphics.Paint.Style.FILL_AND_STROKE);
            textPaint.setStrokeWidth(stroke);
            textPaint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        } else if (this.cfg.bold) {
            textPaint.setFakeBoldText(true);
        }
        if (this.cfg.bold && wi >= 3) {
            textPaint.setFakeBoldText(true);
        }
        return textPaint;
    }

    /**
     * 行距换算：配置里的 lineSpacing 是「行距 = 字号 × 倍数」（Kindle 语义，1.5 = 1.5 个字高），
     * 而 StaticLayout 的 spacingMult 乘的是【字体自带行高】（本机方正新书宋 ≈1.42×字号），
     * 直接用会把 1.5 变成 ≈2.1 倍 —— 所以这里换算一下。
     */
    private float spacingMult(TextPaint textPaint) {
        android.graphics.Paint.FontMetricsInt fm = textPaint.getFontMetricsInt();
        int natural = fm.descent - fm.ascent;
        if (natural <= 0) {
            return this.cfg.lineSpacing;
        }
        float mult = this.cfg.lineSpacing * (float) this.cfg.fontSize / (float) natural;
        return Math.max(0.5f, Math.min(3.0f, mult));
    }

    private StaticLayout buildLayout(String string, int n, int n2) {
        long t0 = android.os.SystemClock.uptimeMillis();
        TextPaint textPaint = this.newPaint();
        long t1 = android.os.SystemClock.uptimeMillis();
        CharSequence cs = this.styledSlice(string, n2, textPaint);
        long t2 = android.os.SystemClock.uptimeMillis();
        StaticLayout sl = new StaticLayout(cs, textPaint, this.layoutWidth(n), Layout.Alignment.ALIGN_NORMAL, this.spacingMult(textPaint), 0.0f, false);
        long t3 = android.os.SystemClock.uptimeMillis();
        if (t3 - t0 > 25) {
            android.util.Log.d("DSHCRASH", "分页慢：paint=" + (t1 - t0) + "ms slice=" + (t2 - t1)
                    + "ms layout=" + (t3 - t2) + "ms 总=" + (t3 - t0) + "ms 字符=" + string.length()
                    + " 字间距=" + this.cfg.letterSpace + " 主线程="
                    + (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()));
        }
        return sl;
    }

    /**
     * P26：标题判定**只认目录条目**（EPUB 用真目录；TXT 用扫描结果），不再用"看起来像标题"的启发式兜底。
     * 原因：兜底拿到的是"段落折行后的行文本"，行尾常没有标点 → 容易被误判成标题 →
     * 该行被放大 1.35 倍加粗居中 → 行变高 → 分页点漂移、页面提前断页。
     * 目录本身就是权威来源（与 isChapterStart 的 P23 修复同源）。
     */
    private boolean isHeadingAt(int n, String string) {
        if (n < 0 || this.toc == null || this.toc.isEmpty()) {
            return false;
        }
        TxtToc.Entry entry = TxtToc.entryAt(this.toc, n);
        return entry != null && entry.offset == n;
    }

    /**
     * 给一页文字上样式：
     *   · 标题行：RelativesizeSpan 放大 + 加粗 + 居中（三级标题分别 1.35 / 1.18 / 1.0）；
     *   · 正文首行缩进：逐字符 ReplacementSpan（API19 的 LeadingMarginSpan 是按【整段】生效的，
     *     挂整段会把每一行都缩进，实测过，只有逐字符 ReplacementSpan 才能只缩第一行）。
     */
    private CharSequence styledSlice(String string, int n, TextPaint textPaint) {
        if (string == null || string.length() == 0) {
            return string;
        }
        int n2 = this.cfg.indentPx();
        try {
            SpannableString spannableString = new SpannableString((CharSequence)string);
            boolean bl = false;
            int n3 = 0;
            while (n3 < string.length()) {
                int n4 = string.indexOf(10, n3);
                int n5 = n4 < 0 ? string.length() : n4;
                String string2 = string.substring(n3, n5).trim();
                if (string2.length() > 0) {
                    int n6;
                    int n7 = n6 = n < 0 ? -1 : n + n3;
                    if (this.isHeadingAt(n6, string2)) {
                        int n8 = this.headingLevelAt(n6, string2);
                        float f = n8 <= 1 ? 1.35f : (n8 == 2 ? 1.18f : 1.0f);
                        if (f != 1.0f) {
                            spannableString.setSpan((Object)new RelativeSizeSpan(f), n3, n5, 33);
                        }
                        spannableString.setSpan((Object)new StyleSpan(1), n3, n5, 33);
                        spannableString.setSpan((Object)new AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER), n3, n5, 33);
                    } else if (n2 > 0) {
                        // P26 修复：首行缩进必须绑定【段落开始】，不是【页首】。
                        // 分页可能切在段落中间 —— 这时切片第一行是跨页段落的延续行，
                        // 必须**顶格**（判断依据：页首的前一个字符不是 '\n'）。
                        // 分页切割不能改变文本流状态：上一页没结束的段落，下一页第一行不缩进。
                        boolean pageHeadIsParaStart = n3 > 0
                                || n <= 0
                                || (n - 1 < this.text.length() && this.text.charAt(n - 1) == '\n');
                        if (pageHeadIsParaStart) {
                            spannableString.setSpan((Object)new FirstLineIndentSpan(n2), n3, Math.min(n5, n3 + 1), 33);
                        }
                    }
                    bl = true;
                }
                if (n4 < 0) break;
                n3 = n4 + 1;
            }
            return bl ? spannableString : string;
        }
        catch (Throwable throwable) {
            return string;
        }
    }

    /** 标题级别：优先用目录条目（TxtToc.Entry）的级别，目录还没好就按 TxtToc 同源规则猜 */
    private int headingLevelAt(int n, String string) {
        // P26：与 isHeadingAt 同步收紧 —— 只认目录条目（isHeadingAt 已保证命中才会走到这），
        // 不再走 TxtToc.levelOf 的启发式兜底。
        TxtToc.Entry entry;
        if (n >= 0 && this.toc != null && !this.toc.isEmpty() && (entry = TxtToc.entryAt(this.toc, n)) != null && entry.offset == n) {
            return entry.level;
        }
        return 2;
    }

    // P26：isHeadingLine 的包装方法已删除 —— 标题判定全部只认目录（isHeadingAt/headingLevelAt/isChapterStart），
    // "看起来像标题"的启发式只在 TxtToc.scan（建目录）时用一次，之后不再参与任何排版/分页决策。

    /** CBZ：一屏一张图，等比缩放居中；解码交给 CbzBook（按屏幕尺寸降采样 + 单页驻留，翻页前回收上一页） */
    private void drawCbzPage(Canvas canvas) {
        if (this.cbz == null) {
            return;
        }
        int n = this.contentWidth();
        int n2 = this.contentHeight();
        Bitmap bitmap = this.cbz.page(this.cbzIndex, n, n2);
        canvas.drawColor(-1);
        if (bitmap == null) {
            return;
        }
        try {
            float f = Math.min((float)n / (float)bitmap.getWidth(), (float)n2 / (float)bitmap.getHeight());
            int n3 = Math.max(1, Math.round((float)bitmap.getWidth() * f));
            int n4 = Math.max(1, Math.round((float)bitmap.getHeight() * f));
            int n5 = this.padX + (n - n3) / 2;
            int n6 = this.padTop + (n2 - n4) / 2;
            canvas.drawBitmap(bitmap, null, new Rect(n5, n6, n5 + n3, n6 + n4), this.imagePaint());
        }
        catch (Throwable throwable) {
            // empty catch block
        }
    }

    /**
     * 画一页。段间距是"画上去"的排版量：按段落分组 clipRect + translate 下移，
     * 不改文本、不插空行、不动字符偏移 —— 所以阅读位置、目录跳转、翻页边界都不受影响。
     * （同一段间距在 nextPageStart 里也被计入高度，两边算法必须一致。）
     */
    /** 高光：在正文下面垫一条圆角灰带（比整块方灰底好看，像马克笔刷过一道） */
    private void drawHighlightBands(Canvas canvas) {
        if (this.highlights == null || this.highlights.isEmpty()) {
            return;
        }
        if (this.pageStarts.isEmpty() || this.pageLayout == null) {
            return;
        }
        ensureGlyphCache();
        Paint line;                          // 铅笔线
        Paint marker;                        // 灰度荧光笔
        Paint note;                          // 批注页边竖条
        if (Perf.FASTDRAW) {
            // P77：三支画笔常量不变 → 提为字段复用（改造前每帧 new Paint×3）
            if (this.hlLinePaint == null) {
                this.hlLinePaint = TextReaderActivity.newHlLinePaint();
                this.hlMarkerPaint = TextReaderActivity.newHlMarkerPaint();
                this.hlNotePaint = TextReaderActivity.newHlNotePaint();
            }
            line = this.hlLinePaint;
            marker = this.hlMarkerPaint;
            note = this.hlNotePaint;
        } else {
            line = TextReaderActivity.newHlLinePaint();
            marker = TextReaderActivity.newHlMarkerPaint();
            note = TextReaderActivity.newHlNotePaint();
        }
        float w = (float) this.pageLayout.getWidth();
        // P77：只处理与本页有交集的标注 —— 改造前遍历全书标注、逐个 buildRects 后再由
        // selRangesPage 内部丢弃（标注一多，每帧都在白跑）。本页区间 = [页首, 页首+本页切片长)。
        int pageStart = this.pageStarts.get(Math.min(this.page, Math.max(0, this.pageStarts.size() - 1))).intValue();
        int pageStop = pageStart + (this.pageSlice == null ? 0 : this.pageSlice.length());
        // P65：高光矩形 = buildRects(Selection)——完全复用 glyph 布局缓存，禁止重算
        for (int i = 0; i < this.highlights.size(); i++) {
            Selection sel = this.highlights.get(i);
            if (!sel.intersects(pageStart, pageStop)) {
                continue;                    // 与本页不相交 → 跳过（行为不变：原实现也画不出东西）
            }
            java.util.ArrayList<android.graphics.RectF> rects = buildRects(sel);
            for (int ri = 0; ri < rects.size(); ri++) {
                android.graphics.RectF rc = rects.get(ri);
                if (sel.highlightStyle == HL_MARKER) {
                    // 灰度荧光笔：罩住选中字符，圆角 3，硬边
                    canvas.drawRoundRect(rc, 3f, 3f, marker);
                } else if (sel.highlightStyle == HL_PENCIL) {
                    // 铅笔线：矩形底边（≈基线+5），1.5px 深灰 + 每 12px 段 ±0.6px 微抖
                    float y = rc.bottom - 1f;
                    float x = rc.left;
                    int seg = 0;
                    while (x < rc.right) {
                        float xe = Math.min(rc.right, x + 12f);
                        float jy = y + ((seg & 1) == 0 ? -0.6f : 0.6f);
                        canvas.drawLine(x, jy, xe, jy, line);
                        x = xe;
                        seg++;
                    }
                } else {
                    // 批注：页边竖条（版心右缘外的页边区），矩形全高
                    float bx = w + 8f;
                    if (Perf.FASTDRAW) {
                        this.noteRect.set(bx, rc.top, bx + 6f, rc.bottom);
                        canvas.drawRect(this.noteRect, note);
                    } else {
                        canvas.drawRect(new android.graphics.RectF(bx, rc.top, bx + 6f, rc.bottom), note);
                    }
                }
            }
        }
    }

    /** P77：三支高光画笔的构造（FASTDRAW 关时按原样每帧新建，开时提为字段） */
    private static Paint newHlLinePaint() {
        Paint p = new Paint();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(0xFF3A3A3A);
        p.setAntiAlias(false);
        return p;
    }

    private static Paint newHlMarkerPaint() {
        Paint p = new Paint();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFB4B4B4);
        p.setAntiAlias(false);          // 灰块硬边（墨水屏更像"印上去的"）
        return p;
    }

    private static Paint newHlNotePaint() {
        Paint p = new Paint();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF5A5A5A);
        p.setAntiAlias(false);
        return p;
    }
/**
     * P58：标注预览——起点..光标 覆盖的行画虚线框（画在文字下层，不盖字）
     */
    private void drawMarkPreview(Canvas canvas) {
        if (!this.markMode || this.markStart < 0 || this.markCaret < 0 || this.pageLayout == null) {
            return;
        }
        ensureGlyphCache();
        int a2 = Math.min(this.markStart, this.markCaret);
        int b2 = Math.max(this.markStart, this.markCaret) + 1;   // 含光标字
        // P77 FASTDRAW：不再 new Selection / new Paint / new DashPathEffect（预览每帧都画）
        Paint pv;
        if (Perf.FASTDRAW) {
            if (this.markPreviewPaint == null) {
                Paint p = new Paint();
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                p.setColor(0xFF707070);
                this.markPreviewPaint = p;
                this.markPreviewDash = new android.graphics.DashPathEffect(new float[] { 6f, 4f }, 0);
            }
            pv = this.markPreviewPaint;
            pv.setPathEffect(this.markPreviewDash);
        } else {
            pv = new Paint();
            pv.setStyle(Paint.Style.STROKE);
            pv.setStrokeWidth(2f);
            pv.setColor(0xFF707070);
            pv.setPathEffect(new android.graphics.DashPathEffect(new float[] { 6f, 4f }, 0));
        }
        // P65：预览矩形 = buildRects——与最终高光渲染同一 Range，所见即所得
        java.util.ArrayList<android.graphics.RectF> rects = buildRects(a2, b2);
        for (int i = 0; i < rects.size(); i++) {
            android.graphics.RectF rc = rects.get(i);
            canvas.drawRect(rc, pv);
        }
    }

    /** 标记模式：给光标所在段落画一个黑框（墨水屏上用框最清楚，不用底色） */
    /** 漫画页专用画笔：双线性过滤 + 抗锯齿 + 抖动，缩放后的图片边缘不再呈阶梯状 */
    private Paint imagePaint() {
        if (this.imagePaintCache == null) {
            Paint paint = new Paint();
            paint.setFilterBitmap(true);
            paint.setAntiAlias(true);
            paint.setDither(true);
            this.imagePaintCache = paint;
        }
        return this.imagePaintCache;
    }

    private void drawMarkCursor(Canvas canvas) {
        if (!this.markMode || this.markCaret < 0 || this.pageLayout == null || this.pageStarts.isEmpty()) {
            return;
        }
        ensureGlyphCache();
        int base = this.pageStarts.get(Math.min(this.page, Math.max(0, this.pageStarts.size() - 1))).intValue();
        int off = this.markCaret - base;
        if (off < 0 || off >= this.pageSlice.length()) {
            return;      // 光标不在本页
        }
        float x1;
        float x2;
        if (this.glyphLayout == this.pageLayout && this.glyphLeft != null && off < this.glyphLeft.length) {
            // P65：完全复用 glyph 布局缓存（实际绘制左缘 + 实际 advance）
            x1 = this.glyphLeft[off];
            x2 = x1 + this.glyphAdv[off];
        } else {
            x1 = this.pageLayout.getPrimaryHorizontal(off);
            x2 = this.pageLayout.getPrimaryHorizontal(Math.min(this.pageSlice.length(), off + 1));
        }
        int line = this.pageLayout.getLineForOffset(off);
        float top = (float) this.pageLayout.getLineTop(line) + 1f;
        float bot = (float) this.pageLayout.getLineBottom(line) - 1f;
        Paint p2;                       // P77 FASTDRAW：光标画笔/框都提为字段复用（每帧都在画）
        if (Perf.FASTDRAW) {
            if (this.markCaretPaint == null) {
                Paint p = new Paint();
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3f);
                p.setColor(0xFF000000);
                p.setAntiAlias(false);
                this.markCaretPaint = p;
            }
            p2 = this.markCaretPaint;
            this.caretRect.set(x1 - 2f, top, x2 + 2f, bot);
            canvas.drawRect(this.caretRect, p2);
        } else {
            p2 = new Paint();
            p2.setStyle(Paint.Style.STROKE);
            p2.setStrokeWidth(3f);
            p2.setColor(0xFF000000);
            p2.setAntiAlias(false);
            canvas.drawRect(new android.graphics.RectF(x1 - 2f, top, x2 + 2f, bot), p2);
        }
    }

    /** 是不是中日韩表意文字/中文标点（字间距只加给它们，西文不动） */
    private static boolean isCjkChar(char c) {
        return (c >= 0x3000 && c <= 0x303F)      // 中文标点
                || (c >= 0x4E00 && c <= 0x9FFF)   // 基本汉字
                || (c >= 0xFF00 && c <= 0xFFEF)   // 全角
                || (c >= 0x3400 && c <= 0x4DBF);  // 扩展 A
    }

    /**
     * 字间距（P11 / P15 重做）
     *
     * 原来用"逐字符 ReplacementSpan 加宽"实现，功能对但**性能灾难**：
     * ReplacementSpan 会让 StaticLayout 走慢路径，实测一页 798 字要 1.1-1.4 秒，
     * 主线程一分页就 ANR（2026-09-30 22:00 的事故）。
     *
     * 现在改成等效做法：**排版时把行宽收窄**（每行少掉 字数×间距 的宽度），
     * **绘制时再横向拉伸回原宽度** —— 视觉上就是字与字拉开了间距，
     * 字形只被拉伸约 letterSpace/fontSize（1px/46px ≈ 2%，肉眼不可见），开销几乎为零。
     */
    private int layoutWidth(int width) {
        if (this.cfg.letterSpace <= 0 || this.cfg.fontSize <= 0) {
            return width;
        }
        int perLine = Math.max(1, width / Math.max(1, this.cfg.fontSize));
        return Math.max(120, width - this.cfg.letterSpace * perLine);
    }

    /** 绘制时的横向拉伸系数（把收窄后的行拉回原宽度） */
    private float letterStretch() {
        if (this.cfg.letterSpace <= 0) {
            return 1.0f;
        }
        int target = this.contentWidth();
        int laid = this.layoutWidth(target);
        return laid <= 0 ? 1.0f : (float)target / (float)laid;
    }

    private void drawPage(Canvas canvas) {
        canvas.translate(0.0f, (float)this.kindleTopGap(this.pageStarts.get(Math.min(this.page, this.pageStarts.size() - 1))));
        // 字间距：收窄排版 + 这里拉伸回原宽（等效字间距，见 letterStretch 注释）
        float f = this.letterStretch();
        if (f != 1.0f) {
            canvas.scale(f, 1.0f);
        }
        StaticLayout staticLayout = this.pageLayout;
        if (staticLayout == null) {
            return;
        }
        int n = this.cfg.paraGapPx();
        int n2 = staticLayout.getLineCount();
        // P60 修复：段间距=0 时也要走逐行两端对齐（原来 n<=0 直接整版直绘，
        // 两端对齐/避头尾空洞消化全部失效——用户设段距 0 后"标点空白"复现的真凶）
        if (n2 <= 1) {
            staticLayout.draw(canvas);
            return;
        }
        int n3 = this.contentWidth();
        int n4 = 0;
        int n5 = 0;
        for (int i = 1; i <= n2; ++i) {
            boolean bl;
            boolean bl2 = bl = i == n2 || TextReaderActivity.isParagraphStart(this.pageSlice, staticLayout, i) && !TextReaderActivity.isBlankLine(this.pageSlice, staticLayout, i - 1);
            if (!bl) continue;
            int n6 = staticLayout.getLineTop(n5) + n4;
            int n7 = staticLayout.getLineBottom(i - 1) + n4;
            canvas.save();
            canvas.clipRect(-this.padX, n6, n3 + this.padX, n7);
            canvas.translate(0.0f, (float)n4);
            this.drawGroupLines(canvas, staticLayout, n5, i - 1, n3);
            canvas.restore();
            if (i >= n2) continue;
            n4 += n;
            n5 = i;
        }
    }

    /**
     * P29：组内**逐行**绘制 + 行尾空洞均摊（中文两端对齐，Kindle 观感的关键）。
     * 背景：CJK 避头尾（ICU/UAX#14）会把"字+句号"整体挪到下一行，行尾留下 1~2 字的空洞
     *（实测《巨人的陨落》"…用的碎▁▁ / 布。…"）——引擎级行为，文本层无法消除。
     * 做法：绘制时若普通行的行尾空洞在 0.45~3 字宽之间，把空隙**均摊到该行字与字之间**；
     * 段末行（天然短）与标题行（有居中/放大 span）保持原样。断行、分页、文本一概不动。
     */
    /** P65：glyph 布局缓存按需构建（offscreen 重放 drawGroupLines 的写缓存路径） */
    private void ensureGlyphCache() {
        if (this.glyphLayout == this.pageLayout && this.glyphLeft != null) {
            return;
        }
        if (this.pageLayout == null || this.pageSlice == null) {
            return;
        }
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas off = new android.graphics.Canvas(bmp);
        int save = off.save();
        try {
            this.drawGroupLines(off, this.pageLayout, 0, this.pageLayout.getLineCount() - 1,
                    this.contentWidth());
        } catch (Throwable t) {
            // ignore
        }
        off.restoreToCount(save);
    }

    // ---------------- P64：文本 Token 分类 + 全角标点微调（Canvas 自绘红利，不插空格） ----------------

    static final int TC_CJK = 0;      // 汉字/假名/全角区
    static final int TC_LATIN = 1;    // 拉丁字母
    static final int TC_DIGIT = 2;    // 数字
    static final int TC_PUNCT = 3;    // 半角符号
    static final int TC_OTHER = 4;    // 其他

    /** 字符分类：CJK / Latin / 数字 / 半角标点 / 其他（tokenize 的最小单元） */
    /** P68：西文 Token——Latin/数字/半角符号/空格（连续串整段绘制，保留字体 kerning） */
    static boolean isWestToken(char c) {
        int cl = classify(c);
        return cl == TC_LATIN || cl == TC_DIGIT || cl == TC_PUNCT || c == ' ';
    }

    static int classify(char c) {
        if ((c >= 0x2E80 && c <= 0x9FFF) || (c >= 0xF900 && c <= 0xFAFF)
                || (c >= 0xFF00 && c <= 0xFFEF) || (c >= 0x3000 && c <= 0x303F)
                || (c >= 0x2000 && c <= 0x206F)) {
            return TC_CJK;
        }
        if (c >= '0' && c <= '9') {
            return TC_DIGIT;
        }
        if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
            return TC_LATIN;
        }
        if (c > 0 && c < 0x7F) {
            return TC_PUNCT;
        }
        return TC_OTHER;
    }

    /**
     * 全角标点微调：绘制 x 偏移（em 比例）——**只挪字形位置，不改 advance、不插空格**，
     * 所以断行/分页完全不受影响（Canvas 逐字绘制的红利）。
     * 目标：引号/括号/句读的左右留白更均衡，符合电子书排版观感。
     */
    static float punctShift(char c, float em) {
        switch (c) {
            case '“': case '‘': return 0.06f * em;    // 前引号字面偏右上：微右移补左空
            case '”': case '’': return -0.04f * em;   // 后引号微左移
            case '《': case '（': case '【': case '「': return 0.04f * em;
            case '》': case '）': case '】': case '」': return -0.04f * em;
            case '。': case '，': case '、': return 0.06f * em;   // 句读字面在左下：微右移让留白左右均衡
            case '：': case '；': return 0.03f * em;
        }
        return 0f;
    }

    /**
     * P67：中英混排 kerning——按**前后字符类型**调整全角标点位置（叠加在 punctShift 基础上）。
     * 原则：中文标点守中文排版规则；英文/数字旁的中文标点收紧空隙（避免贴近错误字符）；
     *       半角标点（ASCII）守 Latin 规则不动。
     * 只挪字形 x，不改 advance（断行/分页不受影响）。
     */
    static float mixedKern(char punct, char prevCh, char nextCh, float em) {
        boolean prevLat = (classify(prevCh) == TC_LATIN || classify(prevCh) == TC_DIGIT);
        boolean nextLat = (classify(nextCh) == TC_LATIN || classify(nextCh) == TC_DIGIT);
        boolean prevSp = (prevCh == ' ');
        boolean nextSp = (nextCh == ' ');
        float k = 0f;
        switch (punct) {
            case '，': case '。': case '、':
                if (prevLat) {
                    k -= 0.14f * em;       // 英文词后接全角句读：收紧左空（贴住前词）
                }
                break;
            case '：': case '；':
                if (prevLat) {
                    k -= 0.10f * em;
                }
                if (nextLat) {
                    k += 0.06f * em;       // 冒号后接英文：微右让分隔感
                }
                break;
            case '）': case '》': case '】': case '」':
                if (prevLat) {
                    k -= 0.06f * em;       // 闭括号贴近前文（英文词尾）
                }
                break;
            case '（': case '《': case '【': case '「':
                if (nextLat) {
                    k += 0.06f * em;       // 开括号贴近后文（英文词首）
                }
                if (prevLat) {
                    k += 0.10f * em;       // 英文词后的开括号：右移留出分隔
                }
                break;
        }
        if (prevSp) {
            k += 0.04f * em;               // 前面是空格：微右保持视觉节奏
        }
        return k;
    }


    /**
     * P77 FASTDRAW：drawGroupLines 复用的 TextPaint（改造前每次调用都 newPaint()，
     * 而 drawGroupLines 每页至少被 drawPage + ensureGlyphCache 调两次、每个段落组一次）。
     * 关键点：paint 的**全部排版相关属性**都随版面指纹变化，指纹不同就重建，
     * 所以复用后渲染结果与"每次 newPaint()"完全一致。
     */
    private TextPaint groupPaint() {
        String key = this.cfg.fontSize + "/" + (this.cfg.smooth ? 1 : 0) + "/" + this.cfg.contrast
                + "/" + this.cfg.typeface + "/" + this.cfg.letterScale + "/" + this.cfg.weight
                + "/" + (this.cfg.bold ? 1 : 0);
        if (this.groupPaint == null || !key.equals(this.groupPaintKey)) {
            this.groupPaint = this.newPaint();
            this.groupPaintKey = key;
        }
        return this.groupPaint;
    }

    private void drawGroupLines(Canvas canvas, StaticLayout sl, int from, int to, int availW) {
        int start = this.pageStarts.get(Math.min(this.page, this.pageStarts.size() - 1));
        float avail = this.layoutWidth(availW);
        float minGap = this.cfg.fontSize * 0.45f;
        float maxGap = this.cfg.fontSize * 3f;
        // P77 FASTDRAW：画笔提为字段复用（改造前每次调用都新建一支 TextPaint）
        TextPaint paint = Perf.FASTDRAW ? this.groupPaint() : this.newPaint();
        if (glyphLayout != sl || glyphLeft == null || glyphLeft.length < pageSlice.length()) {
            glyphLeft = new float[pageSlice.length() + 1];
            glyphAdv = new float[pageSlice.length() + 1];
            glyphLayout = sl;
        }
        for (int li = from; li <= to; ++li) {
            int ls = sl.getLineStart(li);
            int le = sl.getLineEnd(li);
            if (le <= ls) continue;
            int visEnd = le;
            if (visEnd > ls && this.pageSlice.charAt(visEnd - 1) == '\n') --visEnd;
            if (visEnd <= ls) continue;
            // 坐标系：外层已 translate(0, off)，这里一律用**相对坐标**（getLineTop/Baseline 本身不带 off）。
            // （首个实现把 clip 写成 topAbs=getLineTop+off，在已平移的坐标系里造成双重偏移 → 行被拦腰裁掉。）
            canvas.save();
            canvas.clipRect(-this.padX, (float) sl.getLineTop(li), availW + this.padX, (float) sl.getLineBottom(li));
            int lft = (int) sl.getLineLeft(li);
            int rgt = (int) sl.getLineRight(li);
            float gap = avail - (float) rgt;
            // P32 修复：段末判定看**全局正文**（start+visEnd 处是否 '\n'/书末），
            // 不能用 li==to —— 跨页段落会在页边界被切断，每页最后一行是"段中行"，
            // 误判成段末就不参与均摊 → **每页行尾的空洞都保留**（用户报"每段末尾不对齐"）。
            int globalEnd = start + visEnd;
            boolean paraEnd = globalEnd >= this.text.length() || this.text.charAt(globalEnd) == '\n';
            boolean heading = this.isHeadingAt(start + ls, "");
            // P30/P31：段首行判定。缩进不再依赖 FirstLineIndentSpan（span 在逐字绘制里不渲染），
            // 改为**手动 x0 = 2 字宽**——这样段首行也能参与两端对齐（用户指出"段首行与第二行右缘对不齐"）。
            boolean paraHead = ls == 0
                    ? (start <= 0 || (start - 1 < this.text.length() && this.text.charAt(start - 1) == '\n'))
                    : this.pageSlice.charAt(ls - 1) == '\n';
            // P77 FASTDRAW：不再 pageSlice.substring(ls, visEnd) —— 直接拿 pageSlice + 起止下标绘制，
            // 全页每行省一次字符串分配（onDraw 里唯一的大头分配）。下文原 t.xxx 一律等价换成
            // pageSlice.charAt(ls + i) / drawText(pageSlice, ls+a, ls+b, ...)。
            int len = visEnd - ls;
            if (heading) {
                sl.draw(canvas);            // 标题行：保留居中/放大 span（clip 已限定本行）
            } else {
                // 段首行缩进 2 字（与原 FirstLineIndentSpan 一致），延续行从行左缘起
                // P56：章首页（章首另起一页的页）上的段首不缩进——「章节首段 0 字」
            boolean chapPage = this.isChapterPageStart(start);
            float x0 = (paraHead && !chapPage) ? (float) this.cfg.indentPx() : (float) lft;
                float usable = avail - x0;              // 行起点到版心右缘
                float lineW = (float) rgt - x0;         // 行实际占宽
                float gapLine = usable - lineW;         // 行尾空洞
                float y = (float) sl.getLineBaseline(li);
                // P68：Token 分段绘制——
                //   西文段（Latin/数字/半角标点连续串）整段一次 drawText（字体 kerning/连字保留，
                //   解决逐字绘制的"字母间距异常"）；CJK/全角标点逐字（微调/拉伸/混排 kerning 生效）。
                //   段宽用 measureText 整段实测（真实 glyph advance 累计）。
                // P77 FASTDRAW：逐行缓冲提为字段复用（改造前每行 new float[len+1] / new boolean[len]）。
                // 复用安全：stretch[] 的写入区间是 [0, len-2]，读取上界也是 len-2（见下方两处分支守卫），
                // 所以上一行遗留的更长数组残留值不会被读到。
                float[] ws;
                boolean[] stretch;
                if (Perf.FASTDRAW) {
                    if (this.gTextWidths.length < len + 1) this.gTextWidths = new float[len + 1];
                    if (this.gStretch.length < Math.max(1, len)) this.gStretch = new boolean[Math.max(1, len)];
                    ws = this.gTextWidths;
                    stretch = this.gStretch;
                } else {
                    ws = new float[len + 1];
                    stretch = new boolean[Math.max(1, len)];
                }
                paint.getTextWidths(this.pageSlice, ls, visEnd, ws);
                // 拉伸间隙判定（字符级）：CJK 邻接或空格邻接可拉伸；西文段内部不拉伸
                int stretchCount = 0;
                for (int k = 0; k + 1 < len; ++k) {
                    char a = this.pageSlice.charAt(ls + k);
                    char c = this.pageSlice.charAt(ls + k + 1);
                    boolean s2 = (classify(a) == TC_CJK || classify(c) == TC_CJK)
                            || a == ' ' || c == ' ';
                    stretch[k] = s2;
                    if (s2) {
                        stretchCount++;
                    }
                }
                float extra = 0f;
                if (!paraEnd && len > 1 && gapLine >= minGap && gapLine <= maxGap && stretchCount > 0) {
                    extra = gapLine / (float) stretchCount;   // 拉伸量只分给可拉伸间隙
                }
                float x = x0;
                int k = 0;
                while (k < len) {
                    char ch = this.pageSlice.charAt(ls + k);
                    if (isWestToken(ch)) {
                        // 西文段：连续 Latin/数字/半角符号/段内空格 —— 整段绘制（kerning 保留）
                        int segEnd = k + 1;
                        while (segEnd < len && isWestToken(this.pageSlice.charAt(ls + segEnd))) segEnd++;
                        canvas.drawText(this.pageSlice, ls + k, ls + segEnd, x, y, paint);
                        float segW = paint.measureText(this.pageSlice, ls + k, ls + segEnd);
                        // P77（T0-4）：段内字符 glyph 前缀宽度由"每个字符重复 measureText"改成**累加**。
                        // 推导依据：paint.getTextWidths(pageSlice, ls, visEnd, ws) 已给出**同一支 paint**下
                        // 每个字符的 advance，ws[o] 对应 pageSlice[ls+o]；因此
                        //     sum(ws[k..o-1]) ≡ paint.measureText(pageSlice, ls+k, ls+o)
                        // 唯一可能的差异来自"字符对 kerning / 连字"（字体表存在字对调整时，整段一次
                        // measureText 会把字对调整算进去，逐个 getTextWidths 不会）。所以：
                        //   · 累加值与本段整段实测宽度 segW 相差 ≤0.5px → 该段无字对调整，累加即原实现的
                        //     精确等价（O(L)），这是中西混排页的绝大多数情况；
                        //   · 超过 0.5px → 判定该段确有字对调整，保留原来的逐字 measureText 作为兜底，
                        //     保证渲染结果逐像素一致（这种段很少）。
                        if (Perf.FASTDRAW) {
                            float acc = 0f;
                            for (int o = k; o < segEnd; o++) {
                                glyphLeft[ls + o] = x + acc + punctShift(this.pageSlice.charAt(ls + o), this.cfg.fontSize);
                                glyphAdv[ls + o] = ws[o];
                                acc += ws[o];
                            }
                            if (Math.abs(acc - segW) > 0.5f) {
                                for (int o = k; o < segEnd; o++) {
                                    float px = x + paint.measureText(this.pageSlice, ls + k, ls + o);
                                    glyphLeft[ls + o] = px + punctShift(this.pageSlice.charAt(ls + o), this.cfg.fontSize);
                                    glyphAdv[ls + o] = ws[o];
                                }
                            }
                        } else {
                            // 原实现（O(L²) 前缀测量——仅作 FASTDRAW 关时的对照路径）
                            for (int o = k; o < segEnd; o++) {
                                float px = x + paint.measureText(this.pageSlice, ls + k, ls + o);
                                glyphLeft[ls + o] = px + punctShift(this.pageSlice.charAt(ls + o), this.cfg.fontSize);
                                glyphAdv[ls + o] = ws[o];
                            }
                        }
                        x += segW;
                        if (segEnd < len) {
                            x += (stretch[segEnd - 1] ? extra : 0f);   // 段末间隙拉伸（空格邻接）
                        }
                        k = segEnd;
                    } else {
                        // CJK / 全角标点：逐字（微调 + 混排 kerning + 拉伸）
                        char prevCh = (ls + k > 0) ? this.text.charAt(start + ls + k - 1) : '\0';
                        char nextCh = (start + ls + k + 1 < this.text.length()) ? this.text.charAt(start + ls + k + 1) : '\0';
                        float shift = punctShift(ch, this.cfg.fontSize)
                                + mixedKern(ch, prevCh, nextCh, this.cfg.fontSize);
                        glyphLeft[ls + k] = x + shift;
                        glyphAdv[ls + k] = ws[k];
                        canvas.drawText(this.pageSlice, ls + k, ls + k + 1, x + shift, y, paint);
                        if (k < len - 1) {
                            x += ws[k] + (stretch[k] ? extra : 0f);
                        }
                        k++;
                    }
                }
                if (len > 0) {
                    glyphLeft[ls + len] = x;   // 行末右缘（下一字符左缘）
                }
            }
            canvas.restore();
        }
    }

    /**
     * P64：根据字符索引区间生成高光矩形（**完全复用 glyph 布局缓存的实际数据**）。
     * 同行合并为一个 Rect；跨行拆分：首行部分区域、中间完整行、末行部分区域。
     * 返回的 RectF 同时携带行高信息（top/bottom 供铅笔线/批注竖条定位）。
     *
     * P77 FASTDRAW：改造前每次调用都 new ArrayList + 每个矩形 new RectF（每帧几十个），现在
     * 复用同一份输出列表 + RectF 池。注意返回的列表是**共享的**，调用方必须"拿到就立刻遍历完、
     * 不能再存"——现有两处调用（drawHighlightBands / drawMarkPreview）都是即刻遍历，安全。
     * FASTDRAW 关时仍走原来的逐次分配路径。
     */
    private java.util.ArrayList<android.graphics.RectF> buildRects(Selection sel) {
        return buildRects(sel.startCharIndex, sel.endCharIndex);
    }

    /** P77：区间版本（drawMarkPreview 用，避免每帧 new Selection） */
    private java.util.ArrayList<android.graphics.RectF> buildRects(int selStart, int selEnd) {
        java.util.ArrayList<android.graphics.RectF> out =
                Perf.FASTDRAW ? this.rectOut : new java.util.ArrayList<android.graphics.RectF>();
        if (Perf.FASTDRAW) {
            this.rectOut.clear();
            this.rectPoolUsed = 0;
        }
        if (this.pageLayout == null || this.pageStarts.isEmpty() || !selRangesPage(selStart, selEnd)) {
            return out;
        }
        int base = this.pageStarts.get(Math.min(this.page, Math.max(0, this.pageStarts.size() - 1))).intValue();
        int len = this.pageLayout.getText().length();
        int s0 = Math.max(0, Math.min(len, selStart - base));
        int e0 = Math.max(0, Math.min(len, selEnd - base));
        if (e0 <= s0) {
            return out;
        }
        int l0 = this.pageLayout.getLineForOffset(s0);
        int l1 = this.pageLayout.getLineForOffset(Math.max(s0, e0 - 1));
        for (int li = l0; li <= l1; li++) {
            int ls = this.pageLayout.getLineStart(li);
            int leVis = this.pageLayout.getLineEnd(li);
            if (leVis > ls && leVis <= pageSlice.length() && this.pageSlice.charAt(leVis - 1) == '\n') {
                leVis--;
            }
            if (leVis <= ls) {
                continue;
            }
            // 行内 x 区间：首行从选区起点字、中间完整行、末行到终点字右缘——**全部查 glyph 缓存**
            float x1;
            float x2;
            int a = Math.max(s0, ls);
            int b = Math.min(e0, leVis);
            if (glyphLayout == this.pageLayout && glyphLeft != null && b <= glyphLeft.length && a >= ls) {
                x1 = glyphLeft[a];
                if (b > a) {
                    x2 = glyphLeft[b - 1] + glyphAdv[b - 1];   // 终点字符右缘 = 实际 advance 累计
                } else {
                    x2 = x1;
                }
            } else {
                // 缓存不可用（标题行等）：回退 layout 测量（不推荐路径）
                x1 = this.pageLayout.getPrimaryHorizontal(a);
                x2 = this.pageLayout.getPrimaryHorizontal(Math.max(0, Math.min(len, b)));
            }
            if (x2 <= x1) {
                continue;
            }
            float top = (float) this.pageLayout.getLineTop(li);
            float bot = (float) this.pageLayout.getLineBottom(li);
            out.add(this.rectAt(x1, top, x2, bot));
        }
        return out;
    }

    /** P77 FASTDRAW：从池里取一个 RectF 复用（FASTDRAW 关时就是 new，保持原路径） */
    private android.graphics.RectF rectAt(float l, float t, float r, float b) {
        if (!Perf.FASTDRAW) {
            return new android.graphics.RectF(l, t, r, b);
        }
        android.graphics.RectF rc;
        if (this.rectPoolUsed < this.rectPool.size()) {
            rc = this.rectPool.get(this.rectPoolUsed);
        } else {
            rc = new android.graphics.RectF();
            this.rectPool.add(rc);
        }
        this.rectPoolUsed++;
        rc.set(l, t, r, b);
        return rc;
    }

    /** 选区是否与本页有交集（跨页选区只画本页部分） */
    private boolean selRangesPage(Selection sel) {
        return this.selRangesPage(sel.startCharIndex, sel.endCharIndex);
    }

    /** P77：区间版本的同一判据（buildRects 的 int 重载共用） */
    private boolean selRangesPage(int from, int to) {
        if (this.pageStarts.isEmpty()) {
            return false;
        }
        int base = this.pageStarts.get(Math.min(this.page, Math.max(0, this.pageStarts.size() - 1))).intValue();
        return to > base && from < base + this.pageSlice.length();
    }

    private static boolean isParagraphStart(String string, StaticLayout staticLayout, int n) {
        if (string == null || n <= 0 || n >= staticLayout.getLineCount()) {
            return false;
        }
        int n2 = staticLayout.getLineStart(n);
        return n2 > 0 && n2 <= string.length() && string.charAt(n2 - 1) == '\n';
    }

    private static boolean isBlankLine(String string, StaticLayout staticLayout, int n) {
        if (string == null || n < 0 || n >= staticLayout.getLineCount()) {
            return false;
        }
        int n2 = staticLayout.getLineStart(n);
        int n3 = Math.min(string.length(), staticLayout.getLineEnd(n));
        for (int i = n2; i < n3; ++i) {
            char c = string.charAt(i);
            if (c == '\n' || c == '\r' || c == ' ' || c == '　') continue;
            return false;
        }
        return true;
    }

    private int contentWidth() {
        return Math.max(120, this.readerView.getWidth() - this.padX * 2);
    }

    private int contentHeight() {
        return Math.max(120, this.readerView.getHeight() - this.padTop - this.padBottom);
    }

    /**
     * P23 版心（重设计）：**上下边距分开**，普通 顶4%/底5%、沉浸 顶3%/底3.5%（基准 marginY=5 时）。
     * 目标：正文区高度占屏幕可用高度 ~85–90%，每页 16–17 行；左右边距(6%)始终略大于上下。
     * 实现见 {@link #updateMargins}：topPct = marginY−1(普通)/−2(沉浸)，botPct = marginY(普通)/−1.5(沉浸)。
     */

    private int nextPageStart(int n) {
        return this.nextPageStart(n, this.pageW > 0 ? this.pageW : this.contentWidth(), this.pageH > 0 ? this.pageH : this.contentHeight());
    }

    /**
     * 从 from 开始算下一页起点：用 StaticLayout 精确按高度切，段间距累加进高度，
     * 章/卷标题另起一页（本页至少 2 行才切，避免只显示一两行的空页）。
     * 传入宽高版本给后台线程用（后台算页首表时不读 View）。
     */
    /** 这一页是不是「卷 / 章」开头（Kindle 在这类页面顶部留白 + 整屏刷新一次） */
    private boolean isChapterPageStart(int off) {
        if (!this.cfg.kindle || this.toc == null || this.toc.isEmpty() || off <= 0) {
            return false;
        }
        TxtToc.Entry e = TxtToc.entryAt(this.toc, off);
        return e != null && e.offset == off && e.level <= 2;
    }

    /** Kindle 章首页顶部留白：分页高度与绘制位移用同一个值，不会把最后一行挤出去 */
    private int kindleTopGap(int off) {
        return this.isChapterPageStart(off) ? (int) (this.cfg.fontSize * 1.4f) : 0;
    }

    private int nextPageStart(int n, int n2, int n3) {
        int n4 = Math.max(200, n2 / Math.max(8, this.cfg.fontSize) * (n3 / Math.max(8, (int)((float)this.cfg.fontSize * this.cfg.lineSpacing) + 8)) * 3);
        int n5 = Math.min(this.text.length(), n + n4);
        if (n5 <= n) {
            return this.text.length();
        }
        String string = this.text.substring(n, n5);
        StaticLayout staticLayout = this.buildLayout(string, n2, n);
        n3 -= this.kindleTopGap(n);        // Kindle：章首页顶部留白要算进分页高度
        n3 -= 6;                           // P21：留 6px 余量，消掉"最后一行比可视区多出几个像素"的舍入越界
        int n6 = this.cfg.paraGapPx();
        int n7 = 0;
        int n8 = 0;
        int n9 = 0;
        while (n9 < staticLayout.getLineCount()) {
            if (n9 > 0 && n6 > 0 && TextReaderActivity.isParagraphStart(string, staticLayout, n9) && !TextReaderActivity.isBlankLine(string, staticLayout, n9 - 1)) {
                n7 += n6;
            }
            if (n9 > 0 && n8 >= 2 && this.cfg.breakChapter && this.isChapterStart(string, staticLayout, n9, n) || staticLayout.getLineBottom(n9) + n7 > n3) break;
            n8 = n9++;
        }
        // 诊断：这一页排得出奇地短 → 把分页内部数字全打出来（定位"大片空白"用，默认关）
        if (DEBUG_PAGING && n9 - n < 260) {
            android.util.Log.d("DSHPAGE", "SHORT base=" + n + " n4=" + n4 + " sliceLen=" + string.length()
                    + " layoutLines=" + staticLayout.getLineCount() + " budget=" + n3
                    + " fitLines=" + (n8 + 1) + " lastBottom=" + staticLayout.getLineBottom(n8) + " n7=" + n7
                    + " breakAtLine=" + n9
                    + " breakBottom=" + (n9 < staticLayout.getLineCount() ? staticLayout.getLineBottom(n9) : -1)
                    + " paraGap=" + n6 + " breakChapter=" + this.cfg.breakChapter
                    + " end=" + (n + staticLayout.getLineEnd(n8)));
        }
        if ((n9 = n + staticLayout.getLineEnd(n8)) <= n) {
            n9 = Math.min(this.text.length(), n + 200);
        }
        // ---- 标点禁则：**已彻底移除**（P26 定案）----
        // 最终策略（用户定案）：「正文连续性 > 页面填充率 > 标点避让」——标点只做弱约束，
        // 不允许为保护标点提前空出 1~2 个汉字位置；少量标点出现在页首/页尾可以接受。
        // 页内断行由 StaticLayout（ICU / UAX#14）决定，与 Kindle 行为一致；页边界不再做任何回退。
        // （历史：P19 曾做"页首禁则"回退最多 3 字 → 页末空洞；P21 收到 1 字；P24 加"半行规则"；
        //   实测触发 0 次，P26 按用户要求彻底删除。）
        return n9;
    }

    /** 这一行是不是「卷 / 章」级标题的开头（P3：章首另起一页）；判定优先用目录级别 */
    private boolean isChapterStart(String string, StaticLayout staticLayout, int n, int n2) {
        if (!TextReaderActivity.isParagraphStart(string, staticLayout, n)) {
            return false;
        }
        int n3 = staticLayout.getLineStart(n);
        if (n3 <= 0 || n3 >= string.length()) {
            return false;
        }
        int n4 = n2 + n3;
        // P23 修复（"页面大片空白"的根因）：**只认目录里的条目**，去掉"看起来像标题"的启发式兜底。
        // 兜底拿到的是"段落折行后的第一行"，而折行后的行尾常常没有标点 → isHeadingLine 误判成标题
        // → 分页提前断页。实测：某页只排 9 行，可用 1223px 只用了 713px（空 510px），why=段落结束。
        // 目录本身（EPUB 用真目录；TXT 用扫描结果）就是权威判定来源，不需要再猜一次。
        if (this.toc == null || this.toc.isEmpty()) {
            return false;
        }
        TxtToc.Entry entry = TxtToc.entryAt(this.toc, n4);
        return entry != null && entry.offset == n4 && entry.level <= 2;
    }

    /** 保证已知页首表至少有 index+1 项（懒分页：翻到哪算到哪，书末不追加空白页） */
    private void ensurePageStarts(int n) {
        int n2;
        int n3;
        while (this.pageStarts.size() <= n + 1 && this.pageStarts.get(this.pageStarts.size() - 1) < this.text.length() && (n3 = this.nextPageStart(n2 = this.pageStarts.get(this.pageStarts.size() - 1).intValue())) > n2 && n3 < this.text.length()) {
            this.pageStarts.add(n3);
        }
    }

    /** 按当前页排好 StaticLayout 并刷新状态栏；CBZ 模式下只刷新状态栏与重绘 */
    private void ensureLayout() {
        int n;
        if (this.cbzMode) {
            this.updateBars();
            this.readerView.invalidate();
            Perf.invalidated();      // P77：invalidate 打点
            return;
        }
        this.ensurePageStarts(this.page);
        int n2 = this.pageStarts.get(Math.min(this.page, this.pageStarts.size() - 1));
        int n3 = n = this.page + 1 < this.pageStarts.size() ? this.pageStarts.get(this.page + 1).intValue() : this.text.length();
        // P24 补洞：页首表可能留下"洞"（远章跳转的锚点、设置变更后的锚点等），
        // 使得 [本页, 下一页) 横跨几千字 → buildLayout 做巨型布局 → 主线程卡死。
        // 实测 ANR 现场：prevPage → ensureLayout → buildLayout（翻回上一页时踩到）。
        // 处理：用"正常一页"的量去算真正的下一页首，并把表中这一页的边界收敛过来
        //（只把边界往前挪，不丢任何字符，页与页仍然首尾相接）。
        if (n - n2 > MAX_PAGE_CHARS) {
            int healed = this.nextPageStart(n2);
            if (healed > n2 && healed < n) {
                n = healed;
                this.pageStarts.set(this.page + 1, n);
            } else {
                n = Math.min(n, n2 + MAX_PAGE_CHARS);
            }
        }
        if (n2 >= this.text.length()) {
            n2 = Math.max(0, this.text.length() - 1);
            n = this.text.length();
        }
        this.pageEnd = n;
        // P21：页首跳过换行/空白。分页点经常正好落在段落分隔的 '\n' 上，
        // 不跳的话下一页顶部会先渲染出一两行空白（用户报的"下一页空两行再继续正文"）。
        // 只往后挪页首、不动页尾，被跳过的都是换行符本身（不显示内容），所以不会丢字。
        while (n2 < n && (this.text.charAt(n2) == '\n' || this.text.charAt(n2) == '\r')) {
            ++n2;
        }
        this.pageSlice = this.text.substring(n2, Math.max(n2, n));
        // P77 LAYCACHE：命中复用缓存则直接拿旧 StaticLayout（layoutDone/layoutReused 在 layoutForPage 里打点）
        this.pageLayout = this.layoutForPage(this.pageSlice, n2, n);
        this.debugLogPage(n2, n);
        this.updateBars();
        if (Perf.DIRTY) {
            // P77 DIRTY（默认关）：只脏"正文区"（readerView 内去掉上下留白那两条），
            // 关掉时走的仍是原来的整 View invalidate()，与现状逐行一致。
            int w = this.readerView.getWidth();
            int h = this.readerView.getHeight();
            this.dirtyRect.set(0, Math.max(0, this.padTop), Math.max(0, w), Math.max(0, h - this.padBottom));
            this.readerView.invalidate(this.dirtyRect);
        } else {
            this.readerView.invalidate();
        }
        Perf.invalidated();      // P77：invalidate 打点
    }

    /**
     * P77 LAYCACHE（T0-2）：StaticLayout 复用缓存。
     *
     * key = 页首偏移 | 页尾偏移 | 版面指纹 | paginationGen —— 四项任一不同都不会命中，
     * 因此一次命中 = "用完全相同的输入再跑一遍 buildLayout 会得到的同一个布局结果"。
     * 命中时记 0ms（Perf.layoutReused），未命中才真的 buildLayout（Perf.layoutDone）。
     * 只替换"重建 StaticLayout"这一步，**分页算法（pageStarts/ensurePageStarts/MAX_SYNC_PAGES）一行不动**：
     * pageSlice 仍由 ensureLayout 照常切出来，缓存的 layout 只是被拿来复用。
     * 清空时机：paginationGen 变化（repaginate：改字号/行距/边距/沉浸/尺寸/方向）→ clearLayoutCache()。
     */
    private StaticLayout layoutForPage(String slice, int offset, int end) {
        if (!Perf.LAYCACHE) {
            StaticLayout sl = this.buildLayout(slice, this.contentWidth(), offset);
            Perf.layoutDone(slice.length());
            return sl;
        }
        String key = this.pageCacheKey(offset, end);
        for (int i = 0; i < LAY_CACHE_MAX; i++) {
            if (this.layLayouts[i] != null && key.equals(this.layKeys[i])) {
                this.layTouched[i] = ++this.layClock;
                Perf.layoutReused(slice.length());
                return this.layLayouts[i];
            }
        }
        StaticLayout sl = this.buildLayout(slice, this.contentWidth(), offset);
        int slot = -1;
        for (int i = 0; i < LAY_CACHE_MAX; i++) {
            if (this.layLayouts[i] == null) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {                       // 满了 → 淘汰最久未用
            slot = 0;
            for (int i = 1; i < LAY_CACHE_MAX; i++) {
                if (this.layTouched[i] < this.layTouched[slot]) {
                    slot = i;
                }
            }
        }
        this.layKeys[slot] = key;
        this.layLayouts[slot] = sl;
        this.layTouched[slot] = ++this.layClock;
        Perf.layoutDone(slice.length());
        return sl;
    }

    /** P77：LAYOUT/BITMAP 共用的整页 key；页尾偏移进 key 是为了防"同一页首、页尾被补洞逻辑改过"时误命中 */
    private String pageCacheKey(int offset, int end) {
        return offset + "|" + end + "|" + this.layoutFingerprint() + "|" + this.paginationGen;
    }

    /** P77 BITMAP：整页位图缓存 key（与 LAYCACHE 同一份指纹） */
    private String pageBitmapKey() {
        int off = this.pageStarts.isEmpty() ? 0
                : this.pageStarts.get(Math.min(this.page, Math.max(0, this.pageStarts.size() - 1))).intValue();
        return this.pageCacheKey(off, this.pageEnd);
    }

    /** P77：版面指纹 —— 只含会改变 buildLayout 结果与页面观感的字段 */
    private String layoutFingerprint() {
        return this.cfg.fontSize + "/" + this.cfg.lineSpacing + "/" + this.cfg.letterScale
                + "/" + this.cfg.weight + "/" + (this.cfg.bold ? 1 : 0) + "/" + this.cfg.typeface
                + "/" + (this.cfg.smooth ? 1 : 0) + "/" + this.cfg.contrast + "/" + this.cfg.letterSpace
                + "/" + this.cfg.paraSpace + "/" + (this.cfg.indent ? 1 : 0)
                + "/" + (this.cfg.breakChapter ? 1 : 0) + "/" + (this.cfg.kindle ? 1 : 0)
                + "/" + (this.immersive ? 1 : 0)
                + "/" + this.padX + "/" + this.padTop + "/" + this.padBottom
                + "/" + this.contentWidth() + "/" + this.layoutWidth(this.contentWidth())
                // toc 影响 styledSlice 的标题 span（TXT 目录是异步加载的，加载完必须让旧布局失效）
                + "/" + (this.toc == null ? -1 : this.toc.size());
    }

    /** P77：代数变化/设置变更 → 旧布局一律作废 */
    private void clearLayoutCache() {
        for (int i = 0; i < LAY_CACHE_MAX; i++) {
            this.layKeys[i] = null;
            this.layLayouts[i] = null;
            this.layTouched[i] = 0L;
        }
        this.layClock = 0L;
    }

    /**
     * 分页自检看门狗（P18/P21）：**只在异常时打日志，正常完全静默**。
     *   lost > 0   = 这一页有字没被排版出来（就是"丢字"）
     *   over > 2   = 最后一个正文行被画到可视区之外（视觉上也是"丢字"）
     * 打开后会逐页打印：[起,止) / 落地字数 / 行数 / 占高 / topGap / 首行是否空 / 末行空洞字数，
     * 用来定位"少字、顶部空行、页末空洞"这类问题（P21 就是这么把三条假设逐一证伪的）。
     */
    private static final boolean DEBUG_PAGING = false;   // 逐页/逐行日志开关（P27 已采完数据：0 行被断行规则挤短>1字）

    private void debugLogPage(int start, int end) {
        if (this.pageLayout == null) {
            return;
        }
        int lines = this.pageLayout.getLineCount();
        if (lines <= 0) {
            return;
        }
        int gap = this.cfg.paraGapPx();
        int gaps = 0;
        for (int i = 1; i < lines; ++i) {
            if (gap > 0 && isParagraphStart(this.pageSlice, this.pageLayout, i)
                    && !isBlankLine(this.pageSlice, this.pageLayout, i - 1)) {
                ++gaps;
            }
        }
        int lastText = -1;
        for (int i = lines - 1; i >= 0; --i) {
            if (this.pageLayout.getLineEnd(i) > this.pageLayout.getLineStart(i)) {
                lastText = i;
                break;
            }
        }
        if (lastText < 0) {
            lastText = lines - 1;
        }
        int drawnBottom = this.pageLayout.getLineBottom(lastText) + gaps * gap + this.kindleTopGap(start);
        int laid = this.pageLayout.getLineEnd(lastText);
        int lost = this.pageSlice.length() - laid;
        // 判据用**真正的裁切线**（View 下沿 − 一个下边距），而不是内容区高度：
        // 内容区高度只是"期望留白"，略微超出只会轻微吃掉底边距，肉眼看不出、也不会被裁；
        // 只有越过裁切线才是真的丢内容。
        int clipBottom = this.readerView.getHeight() - this.padBottom;
        int overClip = drawnBottom - clipBottom;
        // 注意：**不能在这里提前 return** —— 下面还要算 debugInfo（屏幕上要显示）。
        // "正常就静默"的判据放到最后（见方法末尾）。
        // P21 新增指标：页首留白 / 首行是否空（O(1)，随时算）
        int topGap = this.kindleTopGap(start);
        int headBlank = this.pageLayout.getLineEnd(0) <= this.pageLayout.getLineStart(0) ? 1 : 0;
        boolean abnormal = lost > 0 || overClip > 0;

        // ---- P77 LAZYSTAT：昂贵的统计**按需**计算 ----
        // 改造前这里无条件跑一趟"全页行循环"（顺带下面还有一趟逐行 DSHLINE 循环），
        // 只为算"满行利用率/段中短行/末行空洞/换行原因"——正常阅读完全用不到，纯白算。
        // 现在只在下列情况才算：
        //   · DEBUG_PAGING     ：要打逐页日志；
        //   · debugOverlay     ：paging_debug=1，屏上覆盖层要显示这些数；
        //   · Perf.OVERLAY     ：埋点覆盖层打开（调试期）；
        //   · abnormal         ：真异常（丢字/越界）——**必须算**，好让下面 DSHPAGE 那行
        //                        日志仍然带着全部诊断信息，P18 看门狗的可诊断性一点不打折。
        int paras = 0;
        int shortMid = 0;
        int util = 0;
        int lastGapChars = 0;
        String why = "";
        if (DEBUG_PAGING || this.debugOverlay || Perf.OVERLAY || abnormal) {
            int availW = this.layoutWidth(this.contentWidth());
            int lastW = (int) Math.max(0f,
                    this.pageLayout.getLineRight(lastText) - this.pageLayout.getLineLeft(lastText));
            lastGapChars = Math.max(0, Math.round((availW - lastW) / Math.max(1, this.cfg.fontSize)));

            // ---- P22 视觉质量指标 ----
            // paras   = 本页段落数（= 段首缩进行数 + 1）
            // shortMid= **段中**短行数（行宽 < 80%，且不是段落末行）—— 这个 >0 才是真的"提前换行"
            // endPara = 末行是否段落结尾（末行短是正常的，不算"空洞"）
            // util    = 所有非末行的平均行宽利用率（%），衡量"行尾利用率"
            paras = 1;
            long wSum = 0;
            int wCnt = 0;
            for (int i = 0; i < lines; ++i) {
                int ls = this.pageLayout.getLineStart(i);
                int le = this.pageLayout.getLineEnd(i);
                if (le <= ls) {
                    continue;
                }
                if (i > 0 && ls > 0 && this.pageSlice.charAt(ls - 1) == '\n') {
                    ++paras;
                }
                if (i == lastText) {
                    continue;   // 末行不参与"短行/利用率"统计
                }
                int w = (int) (this.pageLayout.getLineRight(i) - this.pageLayout.getLineLeft(i));
                boolean paraEnd = i + 1 < lines
                        && this.pageLayout.getLineStart(i + 1) > 0
                        && this.pageSlice.charAt(this.pageLayout.getLineStart(i + 1) - 1) == '\n';
                if (paraEnd) {
                    continue;   // P22：段落末行本来就短，不能算进"行尾利用率"（否则一页 3–5 段就把均值拉到 85%）
                }
                wSum += w;
                ++wCnt;
                if (w < availW * 80 / 100) {
                    ++shortMid;
                }
            }
            util = wCnt == 0 ? 0 : (int) (wSum * 100 / ((long) wCnt * Math.max(1, availW)));
            // 换行原因（可推导，不需要跨线程状态）
            if (end >= this.text.length()) {
                why = "全书结束";
            } else if (this.pageSlice.length() > 0 && this.pageSlice.charAt(this.pageSlice.length() - 1) == '\n') {
                why = "段落结束";
            } else {
                why = "高度不足";
            }
        }
        // P22 排版调试模式（屏幕上直接显示，不用接 adb 看日志）：
        // 段落编号/区间/行数/满行利用率/段中短行/末行空洞/换行原因
        this.debugInfo = this.debugOverlay
                ? ("排版调试  p=" + this.page + "  [" + start + "," + end + ")"
                    + "\n段落=" + paras + "  行=" + (lastText + 1) + "/" + lines
                    + "  满行利用率=" + util + "%  段中短行=" + shortMid
                    + "\n末行空=" + lastGapChars + "字  lost=" + lost + "  越界=" + overClip
                    + "\n换行原因=" + why)
                : null;
        // "正常就静默"：真异常（有字没排出来 / 越过裁切线）才打日志
        if (!DEBUG_PAGING && !abnormal) {
            return;
        }
        // P27 逐行断行日志：行宽 / 行尾空隙 / 行尾字符 —— 用来回答"行尾空洞由谁引起"
        //（标点禁则？ICU 断行器？还是特殊符号宽度？）
        int availPx = this.layoutWidth(this.contentWidth());
        for (int i = 0; i < lines; ++i) {
            int ls = this.pageLayout.getLineStart(i);
            int le = this.pageLayout.getLineEnd(i);
            if (le <= ls) {
                continue;
            }
            int w = (int) (this.pageLayout.getLineRight(i) - this.pageLayout.getLineLeft(i));
            char endChar = this.pageSlice.charAt(le - 1);
            int lft = (int) this.pageLayout.getLineLeft(i);      // getLineLeft 返回 float，必须转 int 再进 %d
            int rgt = (int) this.pageLayout.getLineRight(i);
            android.util.Log.d("DSHLINE", String.format("p=%d L%02d L=%3d w=%4d gap=%4d (%.1f字) end=U+%04X [%s]",
                    this.page, i, lft, w, availPx - rgt,
                    (availPx - rgt) / (float) Math.max(1, this.cfg.fontSize),
                    (int) endChar,
                    this.pageSlice.substring(Math.max(ls, le - 8), le).replace("\n", "\\n")));
        }
        android.util.Log.d("DSHPAGE", "p=" + this.page + " [" + start + "," + end + ")"
                + " pw=" + this.pageW + " ph=" + this.pageH + " cw=" + this.contentWidth()
                + " ch=" + this.contentHeight() + " toc=" + (this.toc == null ? -1 : this.toc.size())
                + " starts=" + this.pageStarts.size() + " nextIdx=" + (this.page + 1 < this.pageStarts.size() ? this.pageStarts.get(this.page + 1) : -1)
                + " | slice=" + this.pageSlice.length() + " laid=" + laid + " lost=" + lost
                + " lines=" + lines + "/text=" + (lastText + 1) + " paras=" + paras + " gaps=" + gaps
                + " shortMid=" + shortMid + " util=" + util + "%"
                + " bottom=" + drawnBottom + " H=" + this.contentHeight()
                + " overClip=" + overClip + " overMargin=" + (drawnBottom - this.contentHeight())
                + " topGap=" + topGap + " headBlank=" + headBlank + " lastGap=" + lastGapChars + "字"
                + " why=" + why
                + " :: " + this.pageSlice.substring(Math.max(0, this.pageSlice.length() - 12)).replace("\n", "\\n"));
    }

    /**
     * 重新分页：offset < 0 时用配置里记的位置，再退回百分比估算。
     * 关键一步是把 off 本身插成页首（pageStarts.add(idx+1, off)）——
     * 这样改字号/行距后，页首仍然是"上次读到的那个字"，不会看起来像跳页了。
     */
    private void repaginate(int n) {
        boolean bl;
        if (this.cbzMode) {
            int n2 = n >= 0 ? n : (this.cfg.offset >= 0 ? this.cfg.offset : 0);
            int n3 = this.cbz == null ? 0 : this.cbz.count() - 1;
            this.cbzIndex = Math.max(0, Math.min(n3, n2));
            this.paginationReady = true;
            this.ensureLayout();
            return;
        }
        this.pageW = this.contentWidth();
        this.pageH = this.contentHeight();
        ++this.paginationGen;
        // P77：代数变了 → LAYCACHE 旧布局一律作废；BITMAP 位图也作废（版面/设置变了）。
        // 注意：**分页算法本身一行不动**（下面 pageStarts/ensurePageStarts 的逻辑保持原样）。
        this.clearLayoutCache();
        if (Perf.BITMAP) {
            PageBitmapCache.invalidateAll();
        }
        this.pageStarts.clear();
        this.pageStarts.add(0);
        this.paginationReady = false;
        int n4 = n;
        if (n4 < 0) {
            n4 = this.cfg.offset;
        }
        if (n4 < 0) {
            n4 = (int)((double)this.text.length() * ((double)this.loadPercent(this.path) / 100.0));
        }
        if (n4 >= this.text.length()) {
            n4 = Math.max(0, this.text.length() - 1);
        }
        boolean bl2 = bl = n4 >= this.text.length() - 1;
        if (n4 > 0 && n4 < this.text.length()) {
            int n5 = this.pageForOffset(n4);
            boolean inserted = false;
            if (!bl && this.pageStarts.get(n5) < n4) {
                this.pageStarts.add(n5 + 1, n4);
                ++n5;
                inserted = true;
            }
            // P23 关键修复（"正文悬浮在页面中间 / 大片空白"的根因）：
            // 锚点插进来之后，它**后面**的页首还是按"旧边界"算出来的，与锚点不对齐 →
            // 当前页只剩一个尾巴（实测 [5295,5433) 只有 9 行、可用 1223px 只用了 713px）。
            // 恢复阅读 / 改设置 / 进出沉浸 都会走这里，所以每隔几页就冒出一页半空的。
            // 处理：丢掉锚点之后的条目，让它们从锚点重新计算（页与页仍然首尾相接，不丢字）。
            if (inserted) {
                while (this.pageStarts.size() > n5 + 1) {
                    this.pageStarts.remove(this.pageStarts.size() - 1);
                }
            }
            this.page = n5;
            this.ensurePageStarts(this.page + 1);
        } else {
            this.page = 0;
            this.ensurePageStarts(0);
        }
        this.paginationReady = true;
        this.ensureLayout();
        this.startBgPaging();
    }

    /**
     * 后台**有界预取**页首（P16：用户指出"他一次处理一整本书所以异常卡"）
     *
     * 旧实现把**整本书**的页首都排一遍（点开一本书就闷头算十几秒到几分钟），
     * 这正是卡顿的根子。现在改成"读多少算多少"：
     *   · 只算**当前已知末尾之后 LOOKAHEAD_PAGES 页**，算完就停；
     *   · 每翻一页（或跳章）再补一拨，用户走到哪算到哪；
     *   · 结果只在主线程**追加**（pageStarts 是只增的，已算过的页永远有效）；
     *   · 尺寸/设置变了（paginationGen 变了）就整批丢弃重来。
     * 于是内存里只留"读过 + 预取"的那一段，过早的页首不会被反复重算。
     */
    private void startBgPaging() {
        if (this.bgPaging || this.text == null || this.text.length() == 0) {
            return;
        }
        if (this.pageStarts.isEmpty()) {
            return;
        }
        int last = this.pageStarts.get(this.pageStarts.size() - 1);
        if (last >= this.text.length() - 1) {
            return;                       // 已经算到书末，没有可预取的
        }
        this.bgPaging = true;
        final int n = this.pageW > 0 ? this.pageW : this.contentWidth();
        final int n2 = this.pageH > 0 ? this.pageH : this.contentHeight();
        final int n3 = this.paginationGen;
        final String string = this.text;
        final int from = last;
        new Thread(new Runnable(){

            @Override
            public void run() {
                ArrayList<Integer> arrayList = new ArrayList<Integer>();
                arrayList.add(from);
                try {
                    int n4;
                    int n22 = from;
                    int n32 = 0;
                    while (n22 < string.length() && n32++ < LOOKAHEAD_PAGES
                            && (n4 = TextReaderActivity.this.nextPageStart(n22, n, n2)) > n22 && n4 < string.length()) {
                        arrayList.add(n4);
                        n22 = n4;
                    }
                }
                catch (Throwable throwable) {
                    // empty catch block
                }
                final ArrayList<Integer> arrayList2 = arrayList;
                TextReaderActivity.this.runOnUiThread(new Runnable(){

                    @Override
                    public void run() {
                        TextReaderActivity.this.bgPaging = false;
                        if (n3 != TextReaderActivity.this.paginationGen || !TextReaderActivity.this.paginationReady || arrayList2.size() < 2) {
                            return;
                        }
                        int n = TextReaderActivity.this.currentOffset();
                        // P16：只追加（早先算过的页首依然有效，绝不 clear —— 清掉会让页码跳、还要重算）
                        int tail = TextReaderActivity.this.pageStarts.get(TextReaderActivity.this.pageStarts.size() - 1);
                        for (int k = 1; k < arrayList2.size(); ++k) {
                            int off = arrayList2.get(k);
                            if (off > tail) {
                                TextReaderActivity.this.pageStarts.add(off);
                                tail = off;
                            }
                        }
                        TextReaderActivity.this.updateBars();
                        TextReaderActivity.this.page = TextReaderActivity.this.pageForOffset(n);
                        if (TextReaderActivity.this.page < TextReaderActivity.this.pageStarts.size() && (Integer)TextReaderActivity.this.pageStarts.get(TextReaderActivity.this.page) < n && n < TextReaderActivity.this.text.length()) {
                            TextReaderActivity.this.pageStarts.add(TextReaderActivity.this.page + 1, n);
                            TextReaderActivity.this.page = TextReaderActivity.this.page + 1;
                        }
                        TextReaderActivity.this.ensurePageStarts(TextReaderActivity.this.page + 1);
                        TextReaderActivity.this.ensureLayout();
                    }
                });
            }
        }).start();
    }

    /**
     * 沉浸模式（P10）：连续翻满 {@link ReaderConfig#IMMERSIVE_PAGES} 页后隐藏顶栏/页脚/进度条，
     * 只留正文，并把省下来的高度还给正文（重新分页，一页多排几行）。
     * 任何"要调界面"的动作（菜单/目录/设置/读完页）都会立刻退出沉浸。
     */
    // ---------------- 高光标记（P11，仿 Kindle 标注） ----------------

    /** P58：擦去本页高光——删掉与当前页区间有交集的所有标注 */
    private void clearPageHighlights() {
        if (this.highlights.isEmpty() || this.pageStarts.isEmpty()) {
            this.toastText("本页没有高光");
            return;
        }
        int base = this.pageStarts.get(Math.min(this.page, Math.max(0, this.pageStarts.size() - 1))).intValue();
        int removed = 0;
        for (int i = this.highlights.size() - 1; i >= 0; i--) {
            Selection sel = this.highlights.get(i);
            if (sel.intersects(base, this.pageEnd)) {      // 与本页有交集
                this.highlights.remove(i);
                removed++;
            }
        }
        if (removed > 0) {
            Library.putHighlights(this.path, this.highlights);
            this.reloadPageLayout();
        }
        this.toastText(removed > 0 ? ("已擦去本页 " + removed + " 段高光") : "本页没有高光");
    }

    private void enterMarkMode() {
        this.closeMenu();          // 关键：菜单要收起来，不然界面停在上层、按键却在标记模式里
        this.exitImmersive();
        this.markMode = true;
        this.markStart = -1;
        this.markCaret = Math.max(0, Math.min(this.text.length() - 1, this.currentOffset()));
        this.reloadPageLayout();
        this.updateBars();
        this.scheduleMarkTimeout();
        this.toastText("标注[" + HL_STYLE_NAMES[Math.max(1, Math.min(5, AppSettings.getInt("hl_style", 1)))]
                + "]：方向键移到字 · 确定=开始 · 再确定=结束（可反向）");
    }

    private void exitMarkMode() {
        this.markMode = false;
        this.markStart = -1;
        this.markCaret = -1;
        this.markHandler.removeCallbacks(this.markTimeout);
        this.reloadPageLayout();
        this.updateBars();
    }

    /** P56：25 秒无操作自动退出（标记模式的方向键全部变成光标移动，必须有非按键出口防卡死） */
    private void scheduleMarkTimeout() {
        this.markHandler.removeCallbacks(this.markTimeout);
        this.markHandler.postDelayed(this.markTimeout, 25000L);
    }

    /** P56：光标移动——dx=±1 字符，dy=±1 行（同行内取最接近原 x 的字符）；限制在本页内 */
    private void moveCaret(int dx, int dy) {
        if (this.pageLayout == null || this.pageStarts.isEmpty()) {
            return;
        }
        int base = this.pageStarts.get(Math.min(this.page, Math.max(0, this.pageStarts.size() - 1))).intValue();
        int len = this.pageLayout.getText().length();
        if (len <= 0) {
            return;
        }
        int cur = Math.max(0, Math.min(len - 1, this.markCaret - base));
        if (dx != 0) {
            cur = Math.max(0, Math.min(len - 1, cur + dx));
        } else {
            int line = this.pageLayout.getLineForOffset(cur);
            int tl = Math.max(0, Math.min(this.pageLayout.getLineCount() - 1, line + dy));
            if (tl != line) {
                float x = this.pageLayout.getPrimaryHorizontal(cur);
                int ls = this.pageLayout.getLineStart(tl);
                int le = Math.min(this.pageLayout.getLineEnd(tl), len);
                int best = ls;
                float bd = Float.MAX_VALUE;
                for (int o = ls; o < le; ++o) {
                    float ox = this.pageLayout.getPrimaryHorizontal(Math.min(len - 1, o));
                    float dd = Math.abs(ox - x);
                    if (dd < bd) {
                        bd = dd;
                        best = o;
                    }
                }
                cur = best;
            }
        }
        this.markCaret = base + cur;
        this.scheduleMarkTimeout();
        if (this.readerView != null) {
            this.readerView.invalidate();
            Perf.invalidated();      // P77：invalidate 打点
        }
    }

    /** P56：确定键（起点→终点→保存；光标回到起点=取消起点） */
    private void markOk() {
        if (this.markStart < 0) {
            this.markStart = this.markCaret;
            this.toastText("起点已定：移到结束字再按确定（可反向）");
            this.scheduleMarkTimeout();
            if (this.readerView != null) {
                this.readerView.invalidate();
                Perf.invalidated();      // P77：invalidate 打点
            }
            return;
        }
        if (this.markCaret == this.markStart) {
            this.markStart = -1;       // 起点==光标 = 取消起点
            this.toastText("已取消起点");
            this.scheduleMarkTimeout();
            if (this.readerView != null) {
                this.readerView.invalidate();
                Perf.invalidated();      // P77：invalidate 打点
            }
            return;
        }
        int a2 = Math.min(this.markStart, this.markCaret);
        int b2 = Math.max(this.markStart, this.markCaret) + 1;   // 终点字包含在内
        // 与已有同款高光完全重叠则视为删除（再按一次取消）
        int hit = -1;
        for (int i = 0; i < this.highlights.size(); i++) {
            Selection sel = this.highlights.get(i);
            if (sel.sameAs(a2, b2, markStyle())) {
                hit = i;
                break;
            }
        }
        int ms = markStyle();
        if (hit >= 0) {
            this.highlights.remove(hit);
            this.toastText("已取消这段标注");
        } else {
            this.highlights.add(new Selection(a2, b2, ms));
            this.toastText("已标注（" + HL_STYLE_NAMES[ms] + "）· 已退出标注");
        }
        Library.putHighlights(this.path, this.highlights);
        this.markStart = -1;
        this.exitMarkMode();      // P58（用户定案）：标记完成直接退出标注模式
    }

    private int markStyle() {
        return Math.max(1, Math.min(5, AppSettings.getInt("hl_style", 1)));
    }

    /** 光标在段落之间移动；移出当前页就自动翻页 */
    // P56：原段落级 moveMark 已被字级光标模式取代（删除）

    // P56/P62：原段落级 toggleMark 已被字级光标模式取代（删除）

    private void reloadPageLayout() {
        this.pageLayout = null;
        if (Perf.BITMAP) {
            // P77 BITMAP：高光带属于"可缓存内容"，标注增删/擦除后必须让整页位图作废
            PageBitmapCache.invalidateAll();
        }
        this.ensureLayout();
        if (this.readerView != null) {
            this.readerView.invalidate();
            Perf.invalidated();      // P77：invalidate 打点
        }
    }

    private int paraStartAt(int off) {
        int i = Math.max(0, Math.min(off, this.text.length() - 1));
        while (i > 0 && this.text.charAt(i - 1) != '\n') {
            --i;
        }
        return i;
    }

    private int paraEndAt(int off) {
        int i = Math.max(0, Math.min(off, this.text.length()));
        while (i < this.text.length() && this.text.charAt(i) != '\n') {
            ++i;
        }
        return i;
    }

    private int nextParaStart(int off) {
        int e = this.paraEndAt(off);
        int i = e + 1;
        while (i < this.text.length() && this.text.charAt(i) == '\n') {
            ++i;
        }
        return i >= this.text.length() ? off : i;
    }

    private int prevParaStart(int off) {
        int st = this.paraStartAt(off);
        if (st <= 0) {
            return 0;
        }
        return this.paraStartAt(st - 1);
    }

    /** 目录自动适配：小节比章还多、或平均不到一页一个条目 → 只显示到"章"这一级 */
    private int computeAutoTocMax() {
        if (this.toc == null || this.toc.isEmpty()) {
            return 2;
        }
        int lv3 = 0;
        for (int i = 0; i < this.toc.size(); i++) {
            if (this.toc.get(i).level >= 3) {
                ++lv3;
            }
        }
        int total = this.text == null ? 0 : this.text.length();
        int perEntry = total / Math.max(1, this.toc.size());
        if (lv3 > 0 && (lv3 * 2 > this.toc.size() || perEntry < 900)) {
            return 2;      // 小节太密（典型的"每章拆七八个小节"，或者一本小书几十个标题）→ 收敛
        }
        return lv3 > 0 ? 3 : 2;
    }

    private boolean tocVisible(TxtToc.Entry entry) {
        if (this.cfg.tocAuto) {
            return entry.level <= this.tocAutoMax;
        }
        if (this.cfg.tocLevel == 0) {
            return true;
        }
        if (this.cfg.tocLevel == 1) {
            return entry.level <= 2;
        }
        return entry.level == 2;
    }

    private void countTurn() {
        if (!this.cfg.immersive || this.immersive) {
            return;
        }
        ++this.turnsSinceChrome;
        if (this.turnsSinceChrome >= ReaderConfig.IMMERSIVE_PAGES) {
            this.enterImmersive();
        }
    }

    private void enterImmersive() {
        this.immersive = true;
        this.setChromeVisible(false);
        this.refreshMarginsForImmersive();     // P21：沉浸用独立留白 → 需要重排
        RefreshController.fullRefresh(this);   // 整屏重画：把顶栏/页脚从墨水屏上擦干净
    }

    private void exitImmersive() {
        if (!this.immersive) {
            this.turnsSinceChrome = 0;
            return;
        }
        this.immersive = false;
        this.turnsSinceChrome = 0;
        this.setChromeVisible(true);
        this.refreshMarginsForImmersive();     // P21：恢复普通留白 → 重排
        RefreshController.fullRefresh(this);       // 把界面重新画出来
    }

    /** P21：沉浸/普通切换后重算边距并重排（边距变了，页高就变了，必须重排） */
    private void refreshMarginsForImmersive() {
        boolean bl = this.updateMargins(this.viewW(), this.viewH());
        if (bl && this.paginationReady && this.text != null && this.text.length() > 0 && !this.cbzMode) {
            this.repaginate(this.currentOffset());
        }
    }

    private void setChromeVisible(boolean visible) {
        // 用 INVISIBLE 而不是 GONE：顶栏/页脚"看不见"但不改变布局，
        // readerView 的宽高就不会变 → 不会触发 onSizeChanged 重排 →
        // 不会出现"进沉浸那一页只排了几行"（实测 GONE 会因布局竞态排出半页）。
        int v = visible ? 0 : 4;
        if (this.titleBar != null) {
            this.titleBar.setVisibility(v);
        }
        if (this.statusBar != null) {
            this.statusBar.setVisibility(v);
        }
        if (this.kindleBar != null) {
            this.kindleBar.setVisibility(visible ? (this.cfg.kindle && !this.cbzMode ? 0 : 8) : 8);
        }
    }

    private int currentOffset() {
        if (this.cbzMode) {
            return this.cbzIndex;
        }
        if (this.pageStarts.isEmpty()) {
            return 0;
        }
        return this.pageStarts.get(Math.min(this.page, this.pageStarts.size() - 1));
    }

    /**
     * 偏移 → 页号：先对已知页首二分；目标在范围外时最多再补算 MAX_SYNC_PAGES 页，
     * 其余交给后台线程 —— 绝不能在主线程一路算到目标页（远章跳转会 Input dispatch timeout → ANR）。
     */
    private int pageForOffset(int n) {
        int n2;
        int n3 = 0;
        int n4 = this.pageStarts.size() - 1;
        int n5 = 0;
        while (n3 <= n4) {
            n2 = n3 + n4 >>> 1;
            if (this.pageStarts.get(n2) <= n) {
                n5 = n2;
                n3 = n2 + 1;
                continue;
            }
            n4 = n2 - 1;
        }
        // P16 补丁：这里只做**很小**的同步补算（上限 MAX_SYNC_PAGES 页，约 0.5s）。
        // 别把"迭代次数"当上限写 —— ensurePageStarts 每次会补 2 页，
        // 老代码的 `n2 < 150` 实际是 ~300 页同步排版（每页都要建 StaticLayout），
        // 足够把主线程打到 87% CPU 几十秒 → Input dispatch timeout → ANR
        // （实测：120 万字的大书退出沉浸触发 repaginate 时必现）。
        // 远距离跳章现在由"把目标字插成页首"保证落点（见 jumpToChapter），不靠这里补算。
        n2 = 0;
        while (this.pageStarts.get(this.pageStarts.size() - 1) < n && this.pageStarts.get(this.pageStarts.size() - 1) < this.text.length() && n2 < MAX_SYNC_PAGES) {
            int n10 = this.pageStarts.size();
            this.ensurePageStarts(n10);
            n2 += this.pageStarts.size() - n10;
            while (n5 + 1 < this.pageStarts.size() && this.pageStarts.get(n5 + 1) <= n) {
                ++n5;
            }
        }
        return n5;
    }

    /** CBZ 的「目录」＝图片清单（这一模式下 offset 的语义就是图片序号） */
    private static List<TxtToc.Entry> imageToc(CbzBook cbzBook) {
        ArrayList<TxtToc.Entry> arrayList = new ArrayList<TxtToc.Entry>();
        for (int i = 0; i < cbzBook.count(); ++i) {
            arrayList.add(new TxtToc.Entry(1, i, cbzBook.pageName(i)));
        }
        return arrayList;
    }

    private int percent() {
        if (this.cbzMode) {
            return this.cbz == null || this.cbz.count() == 0 ? 0 : (this.cbzIndex + 1) * 100 / this.cbz.count();
        }
        if (this.text.length() == 0) {
            return 0;
        }
        return (int)((long)this.currentOffset() * 100L / (long)this.text.length());
    }

    private void updateBars() {
        int pct = this.percent();
        // Kindle 模式：标题栏只留书名，百分比挪到页脚 + 底部进度条
        this.titleBar.setText((CharSequence)(this.cfg.kindle
                ? this.bookName : this.bookName + "    " + pct + "%"));
        this.statusBar.setText((CharSequence)this.readerStatusText());
        if (this.kindleBar != null) {
            int w = this.getResources().getDisplayMetrics().widthPixels;
            int barW = Math.max(0, Math.min(w, w * pct / 100));
            this.kindleBar.setVisibility(this.immersive ? 8
                    : (this.cfg.kindle && !this.cbzMode ? 0 : 8));
            android.view.ViewGroup.LayoutParams lp = this.kindleBar.getLayoutParams();
            if (lp != null) {
                lp.width = barW;
                lp.height = 3;
                this.kindleBar.setLayoutParams(lp);
            }
        }
    }

    private String readerStatusText() {
        if (this.markMode) {
            return "高光标记 · 上下选段落 · 确定标记/取消 · 左/右退出"
                    + (this.highlights.isEmpty() ? "" : (" · 已标记 " + this.highlights.size() + " 段"));
        }
        if (this.cbzMode) {
            return "第 " + (this.cbzIndex + 1) + " / " + (this.cbz == null ? 0 : this.cbz.count()) + " 页 · 图片 " + Ui.ellipsize(this.cbz == null ? "" : this.cbz.pageName(this.cbzIndex), 16) + (this.cfg.finished ? " · 已读过" : "") + " · A/D 翻页 · S 菜单";
        }
        String string = "";
        TxtToc.Entry entry = TxtToc.entryAt(this.toc, this.currentOffset());
        if (entry != null) {
            string = " · " + Ui.ellipsize(entry.title, 12);
        }
        if (this.cfg.kindle) {
            // Kindle 式页脚：第 x / y 页 · 章节 · 百分比（进度条另画在下面一条）
            int known = this.pageStarts.size();
            boolean all = !this.pageStarts.isEmpty()
                    && this.pageStarts.get(known - 1) >= this.text.length() - 1;
            return (all ? ("第 " + (this.page + 1) + " / " + known + " 页") : ("第 " + (this.page + 1) + " 页"))
                    + string
                    + " · " + this.percent() + "%";
        }
        return "第 " + (this.page + 1) + " 页 · 共 " + this.pageStarts.size() + " 页" + string + " · 目录 " + this.toc.size() + " 条 · 字号 " + this.cfg.fontSize + (this.cfg.finished ? " · 已读过" : "") + " · A/D 翻页 · W 目录 · S 菜单";
    }

    private void openMenu(boolean bl) {
        this.exitImmersive();          // 要调界面了 → 先把界面还回来
        this.menuOpenedByBack = bl;
        this.menuItems.clear();
        this.menuItems.add(RowAdapter.Item.of("继续阅读", this.percent() + "%"));
        this.menuItems.add(RowAdapter.Item.of("目录", this.toc.isEmpty() ? "解析中…" : this.toc.size() + " 条"));
        this.menuItems.add(RowAdapter.Item.of("阅读设置", "字号 · 行距 · 边距 · 段间距 · 缩进"));
        this.menuItems.add(RowAdapter.Item.of("高光标记",
                this.highlights.isEmpty() ? "像刷墨一样划重点" : ("已标记 " + this.highlights.size() + " 段")));
        this.menuItems.add(RowAdapter.Item.of("擦去本页高光", "删掉这一页上的所有标注"));
        this.menuItems.add(RowAdapter.Item.of("全屏刷新", "清残影 · 整屏重绘"));
        this.menuItems.add(RowAdapter.Item.of("返回书架", ""));
        this.menuItems.add(RowAdapter.Item.of("返回首页", ""));
        this.menuAdapter.setItems(this.menuItems);
        this.hideAllLayers();
        this.menuBox.setVisibility(0);
        this.state = 1;
        this.menuList.setFocusableInTouchMode(true);
        this.menuList.setSelection(0);
        this.menuList.requestFocus();
        this.menuList.requestFocusFromTouch();
        this.menuList.setOnItemClickListener(new AdapterView.OnItemClickListener(){

            public void onItemClick(AdapterView<?> adapterView, View view, int n, long l) {
                adapterView.setSelection(n);          // P75：黑框跟随鼠标点击（否则点 B 行、框还在 A 行）
                TextReaderActivity.this.onMenuPick(n);
            }
        });
    }

    private void hideAllLayers() {
        this.menuBox.setVisibility(8);
        this.tocBox.setVisibility(8);
        this.settingBox.setVisibility(8);
        this.finishedBox.setVisibility(8);
    }

    private void closeMenu() {
        this.hideAllLayers();
        this.state = 0;
        this.readerView.invalidate();
        Perf.invalidated();      // P77：invalidate 打点
    }

    private void onMenuPick(int n) {
        switch (n) {
            case 0: {
                this.closeMenu();
                break;
            }
            case 1: {
                this.openToc();
                break;
            }
            case 2: {
                this.openSettings();
                break;
            }
            case 3: {
                this.enterMarkMode();
                break;
            }
            case 4: {
                this.clearPageHighlights();
                break;
            }
            case 5: {
                this.fullRefresh();
                break;
            }
            case 6: {
                this.returnToShelf();
                break;
            }
            default: {
                this.returnHome();
            }
        }
    }

    private void fullRefresh() {
        RefreshController.fullRefresh(this);
        this.toastText("已整屏重绘");
    }

    private void openToc() {
        this.exitImmersive();
        if (this.toc.isEmpty()) {
            this.toastText("正在解析目录，请稍等…");
            return;
        }
        this.tocItems.clear();
        this.tocShown.clear();
        for (int i = 0; i < this.toc.size(); ++i) {
            TxtToc.Entry entry = this.toc.get(i);
            if (!this.tocVisible(entry)) continue;
            this.tocShown.add(i);
            StringBuilder stringBuilder = new StringBuilder();
            for (int j = 1; j < entry.level; ++j) {
                stringBuilder.append("　　");
            }
            stringBuilder.append(entry.title);
            this.tocItems.add(RowAdapter.Item.of(stringBuilder.toString(), ""));
        }
        this.tocItems.add(RowAdapter.Item.of("← 返回阅读", "确定键"));      // 5 键操作：末行
        this.tocAdapter.setItems(this.tocItems);
        this.tocTitle.setText((CharSequence)("目录 " + this.toc.size() + " 条"));
        this.hideAllLayers();
        this.tocBox.setVisibility(0);
        this.state = 2;
        this.tocList.setFocusableInTouchMode(true);
        this.tocList.setSelection(0);
        this.tocList.requestFocus();
        this.tocList.requestFocusFromTouch();
        this.tocList.setOnItemClickListener(new AdapterView.OnItemClickListener(){

            public void onItemClick(AdapterView<?> adapterView, View view, int n, long l) {
                adapterView.setSelection(n);          // P75：黑框跟随鼠标点击
                if (n >= TextReaderActivity.this.tocShown.size()) {
                    TextReaderActivity.this.closeToc();      // 5 键操作：末行 = 返回阅读
                    return;
                }
                TextReaderActivity.this.jumpToChapter(n);
            }
        });
    }

    private void closeToc() {
        this.openMenu(this.menuOpenedByBack);
    }

    /** 目录跳转：TXT/EPUB 跳到字符偏移，CBZ 跳到图片序号；跳完把新位置存起来 */
    private void jumpToChapter(int n) {
        if (n < 0 || n >= this.tocShown.size()) {
            return;
        }
        int n2 = this.tocShown.get(n);
        int n3 = this.toc.get((int)n2).offset;
        if (this.cbzMode) {
            this.hideAllLayers();
            this.state = 0;
            this.cbzIndex = Math.max(0, Math.min(Math.max(0, this.cbz.count() - 1), n3));
            if (this.cbz != null) {
                this.cbz.release();
            }
            this.saveCfg();
            this.ensureLayout();
            this.toastText("已跳到第 " + (this.cbzIndex + 1) + " 页");
            return;
        }
        String string = this.toc.get((int)n2).title;
        this.hideAllLayers();
        this.state = 0;
        int n4 = this.pageForOffset(n3);
        // P16 补丁：页首表改成"读多少算多少"之后，远距离跳章时表里可能还没算到目标字，
        // 而 pageForOffset 的同步补算有上限（MAX_SYNC_PAGES≈300 页）——算不到目标
        // 就会"跳不到位"（实测 120 万字跳第 60 章只落到第 5 章，而且错误位置会被 saveCfg 存下来）。
        // 这里沿用 repaginate 的老办法：直接把目标字插成页首，保证一定落在目标章上；
        // 再补一拨后台预取，别等用户先翻一页。
        if (n3 < this.text.length() && n4 < this.pageStarts.size() && this.pageStarts.get(n4) < n3) {
            this.pageStarts.add(n4 + 1, n3);
            ++n4;
        }
        this.page = n4;
        this.ensurePageStarts(this.page + 1);
        this.ensureLayout();
        this.startBgPaging();
        this.saveCfg();
        this.toastText("已跳到：" + string);
    }

    private void openSettings() {
        this.exitImmersive();
        this.buildSettingsItems();
        this.settingAdapter.setItems(this.settingItems);
        int n = this.settingList.getSelectedItemPosition();
        this.hideAllLayers();
        this.settingBox.setVisibility(0);
        this.state = 3;
        this.settingList.setFocusableInTouchMode(true);
        this.settingList.setSelection(n < 0 ? 0 : n);
        this.settingList.requestFocus();
        this.settingList.requestFocusFromTouch();
        this.settingList.setOnItemClickListener(new AdapterView.OnItemClickListener(){

            public void onItemClick(AdapterView<?> adapterView, View view, int n, long l) {
                adapterView.setSelection(n);          // P75：黑框跟随鼠标点击
                TextReaderActivity.this.activateRow(n);
            }
        });
    }

    private void closeSettings() {
        this.saveCfg();
        this.openMenu(this.menuOpenedByBack);
    }

    private void buildSettingsItems() {
        this.settingItems.clear();
        this.settingItems.add(RowAdapter.Item.of("字号", this.cfg.fontSize + " px"));
        this.settingItems.add(RowAdapter.Item.of("行距", TextReaderActivity.fmt(this.cfg.lineSpacing)));
        this.settingItems.add(RowAdapter.Item.of("横向拉伸（整行等比）", Math.round(this.cfg.letterScale * 100.0f) + "%"));
        this.settingItems.add(RowAdapter.Item.of("左右边距", this.cfg.marginX + "%（" + this.cfg.padXpx(this.viewW()) + " px）"));
        this.settingItems.add(RowAdapter.Item.of("上下边距", this.cfg.marginY + "%（顶" + this.padTop + " / 底" + this.padBottom + " px）"));
        this.settingItems.add(RowAdapter.Item.of("段间距", TextReaderActivity.fmt(this.cfg.paraSpace) + " 字（" + this.cfg.paraGapPx() + " px）"));
        this.settingItems.add(RowAdapter.Item.of("首行缩进", this.cfg.indent ? "开（2 字）" : "关"));
        this.settingItems.add(RowAdapter.Item.of("伪粗体（描边加粗）", this.cfg.bold ? "开" : "关"));
        this.settingItems.add(RowAdapter.Item.of("字体",
                FontStore.name(this.cfg.typeface) + "（第 " + (Math.max(0, Math.min(FontStore.count() - 1, this.cfg.typeface)) + 1)
                        + "/" + FontStore.count() + " 档）"));
        this.settingItems.add(RowAdapter.Item.of("显示平滑", this.cfg.smooth ? "开" : "关（更锐利）"));
        this.settingItems.add(RowAdapter.Item.of("墨色深浅", CONTRAST_NAMES[Math.max(0, Math.min(2, this.cfg.contrast))]));
        this.settingItems.add(RowAdapter.Item.of("屏幕方向", this.cfg.orientation == 0 ? "竖屏" : "横屏"));
        this.settingItems.add(RowAdapter.Item.of("刷新间隔", "每 " + this.cfg.refreshEvery + " 页"));
        this.settingItems.add(RowAdapter.Item.of("生效范围", this.cfg.scopeAll ? "所有书（默认）" : "仅本书"));
        this.settingItems.add(RowAdapter.Item.of("恢复默认设置", "确定键执行"));
        this.settingItems.add(RowAdapter.Item.of("Kindle 排版",
                ReaderConfig.isKindleLayout(this.cfg) ? "已套用（KPW4 风格）" : "确定键套用"));
        this.settingItems.add(RowAdapter.Item.of("自动沉浸",
                this.cfg.immersive ? ("开（翻 " + ReaderConfig.IMMERSIVE_PAGES + " 页隐藏界面）") : "关"));
        this.settingItems.add(RowAdapter.Item.of("章首另起一页",
                this.cfg.breakChapter ? "开（Kindle 式；章末页会留白）" : "关（章节连排，每页排满）"));
        this.settingItems.add(RowAdapter.Item.of("字重（笔画粗细 5 档）",
                ReaderConfig.WEIGHT_NAMES[Math.max(0, Math.min(ReaderConfig.WEIGHT_COUNT - 1, this.cfg.weight))]));
        this.settingItems.add(RowAdapter.Item.of("字间距（每字加空 px）",
                this.cfg.letterSpace + " px"));
        this.settingItems.add(RowAdapter.Item.of("目录层级",
                this.cfg.tocAuto ? "自动适配" : ReaderConfig.TOC_LEVEL_NAMES[Math.max(0, Math.min(2, this.cfg.tocLevel))]));
        this.settingItems.add(RowAdapter.Item.of("← 返回阅读", "确定键"));
    }

    private int viewW() {
        int n = this.readerView == null ? 0 : this.readerView.getWidth();
        return n > 0 ? n : this.getResources().getDisplayMetrics().widthPixels;
    }

    private int viewH() {
        int n = this.readerView == null ? 0 : this.readerView.getHeight();
        return n > 0 ? n : this.getResources().getDisplayMetrics().heightPixels;
    }

    private static String fmt(float f) {
        return String.format(Locale.US, "%.2f", Float.valueOf(f));
    }

    private String rowName(int n) {
        if (n == ROW_WEIGHT) {
            return "字重";
        }
        if (n == ROW_LETTERSPACE) {
            return "字间距";
        }
        if (n == ROW_TOCAUTO) {
            return "目录层级";
        }
        if (n == ROW_BREAK) {
            return "章首另起一页";
        }
        if (n == ROW_IMMERSIVE) {
            return "自动沉浸";
        }
        if (n == ROW_KINDLE) {
            return "Kindle 排版";
        }
        if (n == ROW_BACK) {
            return "返回阅读";
        }
        switch (n) {
            case 0: {
                return "字号";
            }
            case 1: {
                return "行距";
            }
            case 2: {
                return "字距";
            }
            case 3: {
                return "左右边距";
            }
            case 4: {
                return "上下边距";
            }
            case 5: {
                return "段间距";
            }
            case 6: {
                return "首行缩进";
            }
            case 7: {
                return "字重";
            }
            case 8: {
                return "字体";
            }
            case 9: {
                return "显示平滑";
            }
            case 10: {
                return "对比度";
            }
            case 11: {
                return "屏幕方向";
            }
            case 12: {
                return "刷新间隔";
            }
            case 13: {
                return "生效范围";
            }
        }
        return "设置";
    }

    /** 设置行 → ReaderConfig 的设置键（P6：改值的算法只有 ReaderConfig.adjust 一份，这里只做映射） */
    private static String keyOf(int n) {
        switch (n) {
            case 0: {
                return "font";
            }
            case 1: {
                return "line";
            }
            case 2: {
                return "letter";
            }
            case 3: {
                return "marginX";
            }
            case 4: {
                return "marginY";
            }
            case 5: {
                return "paraSpace";
            }
            case 6: {
                return "indent";
            }
            case 8: {
                return "typeface";
            }
            case 9: {
                return "smooth";
            }
            case 10: {
                return "contrast";
            }
        }
        return null;
    }

    private void activateRow(int n) {
        if (n == ROW_TOCAUTO) {
            // 自动 → 全部 → 仅卷章 → 仅章 → 自动
            if (this.cfg.tocAuto) {
                this.cfg.tocAuto = false;
                this.cfg.tocLevel = 0;
            } else if (this.cfg.tocLevel < 2) {
                this.cfg.tocLevel++;
            } else {
                this.cfg.tocAuto = true;
            }
            this.afterSettingChange(n);
            return;
        }
        if (n == ROW_WEIGHT) {
            this.cfg.weight = ReaderConfig.wrap(this.cfg.weight + 1, ReaderConfig.WEIGHT_COUNT);
            this.afterSettingChange(n);
            this.toastText("字重：" + ReaderConfig.WEIGHT_NAMES[this.cfg.weight]);
            return;
        }
        if (n == ROW_LETTERSPACE) {
            this.cfg.letterSpace = (this.cfg.letterSpace + 1) % 4;
            this.afterSettingChange(n);
            this.toastText("字间距：" + this.cfg.letterSpace + " px");
            return;
        }
        if (n == ROW_BREAK) {
            this.cfg.breakChapter = !this.cfg.breakChapter;
            this.afterSettingChange(n);
            this.toastText(this.cfg.breakChapter
                    ? "章首另起一页：开（Kindle 式）" : "章节连续排：每页排满");
            return;
        }
        if (n == ROW_IMMERSIVE) {
            this.cfg.immersive = !this.cfg.immersive;
            if (!this.cfg.immersive && this.immersive) {
                this.exitImmersive();
            }
            this.afterSettingChange(n);
            this.toastText(this.cfg.immersive
                    ? ("已开启：翻 " + ReaderConfig.IMMERSIVE_PAGES + " 页后只留正文") : "已关闭自动沉浸");
            return;
        }
        if (n == ROW_KINDLE) {
            // 一行套用 Kindle（KPW4）排版：宋体 + 行距 1.5 + 无段距 + 首行缩进 + 6%/4% 留白
            ReaderConfig.applyKindle(this.cfg);
            this.afterSettingChange(n);
            this.toastText("已套用 Kindle 排版");
            return;
        }
        if (n == ROW_BACK) {
            this.closeSettings();      // 5 键操作：末行 = 返回阅读
            return;
        }
        if (n == 7) {
            this.cfg.bold = !this.cfg.bold;
            this.afterSettingChange(n);
            return;
        }
        if (n == 11) {
            this.cfg.orientation = this.cfg.orientation == 0 ? 1 : 0;
            this.applyOrientationChange(n);
            return;
        }
        if (n == 13) {
            this.cfg.scopeAll = !this.cfg.scopeAll;
            this.saveCfg();
            this.buildSettingsItems();
            this.rebuildSettingList(n);
            return;
        }
        if (n == 14) {
            this.resetDefaults();
            return;
        }
        this.adjustRow(n, 1);
    }

    /** 左右键：数值行加减（走 ReaderConfig.adjust），刷新间隔单独一档，开关行等同确定 */
    private void adjustRow(int n, int n2) {
        if (n == ROW_WEIGHT) {
            this.cfg.weight = ReaderConfig.wrap(this.cfg.weight + (n2 == 0 ? 1 : n2),
                    ReaderConfig.WEIGHT_COUNT);
            this.afterSettingChange(n);
            return;
        }
        if (n == ROW_LETTERSPACE) {
            this.cfg.letterSpace = Math.max(0, Math.min(3, this.cfg.letterSpace + (n2 == 0 ? 1 : n2)));
            this.afterSettingChange(n);
            return;
        }
        if (n == ROW_BACK) {
            this.closeSettings();
            return;
        }
        if (n == 12) {
            this.cfg.refreshEvery = Cycle.next(REFRESH_CHOICES, this.cfg.refreshEvery, n2);
            this.afterSettingChange(n);
            return;
        }
        String string = TextReaderActivity.keyOf(n);
        if (string == null) {
            this.activateRow(n);
            return;
        }
        ReaderConfig.adjust(this.cfg, string, n2);
        this.afterSettingChange(n);
    }

    /** 改完设置：先记住当前位置 → 存盘 → 重新分页（位置按字符偏移/图片序号保持） */
    private void afterSettingChange(int n) {
        int n2;
        this.cfg.offset = n2 = this.currentOffset();
        this.updateMargins(this.viewW(), this.viewH());
        ReaderConfig.save(this.cfg, this.path);
        this.repaginate(n2);
        this.buildSettingsItems();
        this.rebuildSettingList(n);
        this.toastText(this.rowName(n) + " 已更新");
    }

    private void rebuildSettingList(int n) {
        this.settingAdapter.setItems(this.settingItems);
        this.settingList.setSelection(n);
        this.settingList.requestFocus();
    }

    private void applyOrientationChange(int n) {
        int n2;
        this.cfg.offset = n2 = this.currentOffset();
        ReaderConfig.save(this.cfg, this.path);
        this.buildSettingsItems();
        this.rebuildSettingList(n);
        this.applyOrientation();
        this.toastText("屏幕方向：" + (this.cfg.orientation == 0 ? "竖屏" : "横屏"));
    }

    private void applyOrientation() {
        try {
            this.setRequestedOrientation(this.cfg.orientation == 0 ? 1 : 0);
        }
        catch (Throwable throwable) {
            // empty catch block
        }
    }

    private void resetDefaults() {
        this.cfg.fontSize = 34;
        this.cfg.lineSpacing = 1.15f;
        this.cfg.letterScale = 1.0f;
        this.cfg.marginX = 4;
        this.cfg.marginY = 3;
        this.cfg.marginXPx = 0;
        this.cfg.marginYPx = 0;
        this.cfg.paraSpace = 0.6f;
        this.cfg.indent = true;
        this.cfg.bold = false;
        this.cfg.smooth = true;
        this.cfg.contrast = 0;
        this.cfg.orientation = 0;
        this.cfg.refreshEvery = 15;
        this.afterSettingChange(0);
        this.toastText("已恢复默认设置");
    }

    /** 存进度：cfg.offset（CBZ 是图片序号）+ BookState（百分比按各自口径算） */
    private void saveCfg() {
        if (this.cfg == null) {
            return;
        }
        this.cfg.offset = this.currentOffset();
        ReaderConfig.save(this.cfg, this.path);
        BookState.update(this.path, System.currentTimeMillis(), this.cfg.offset, this.percent(), this.text.length(), this.cfg.finished);   // P33 修复：原来写死 0L，lastTs 恒 0 →「最近阅读」排序失效，「继续阅读」永远给书库第一本
    }

    /** 回书架：一定要显式启动 HomeActivity（否则这个 Activity 结束时可能回到别的 App） */
    private void returnToShelf() {
        this.saveCfg();
        try {
            Intent intent = new Intent((Context)this, HomeActivity.class);
            // NEW_TASK|CLEAR_TASK：彻底销毁任务里的旧 HomeActivity 实例并全新重建。
            // 不能用 CLEAR_TOP|SINGLE_TOP 复用旧实例 —— 实测（阶段25§8）复用实例的窗口表面
            // 在阅读器退出后是坏死的（fb 全黑、面板白屏），只有全新创建的实例才保证完整重绘。
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            intent.putExtra("screen", "library");
            this.startActivity(intent);
        }
        catch (Throwable throwable) {
            // empty catch block
        }
    }

    private void returnHome() {
        this.saveCfg();
        try {
            Intent intent = new Intent((Context)this, HomeActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            this.startActivity(intent);
        }
        catch (Throwable throwable) {
            // empty catch block
        }
    }

    private void toastText(String string) {
        EinkToast.show(this, string);
    }

    /** 翻开读完页：结语由书籍特征生成（字数/卷章/首末章名），CBZ 走画册专用的 buildCbzBlurb() */
    private void openFinished() {
        this.exitImmersive();
        if (this.state == 4) {
            return;
        }
        this.cfg.finished = true;
        this.cfg.finishedAt = System.currentTimeMillis();
        this.cfg.offset = this.currentOffset();
        ReaderConfig.save(this.cfg, this.path);
        BookState.update(this.path, System.currentTimeMillis(), this.cfg.offset, this.percent(), this.text.length(), true);   // P33 修复：同上
        this.finishedItems.clear();
        this.finishedItems.add(RowAdapter.Item.of("返回书架", ""));
        this.finishedItems.add(RowAdapter.Item.of("继续回看", "回到最后一页"));
        this.finishedItems.add(RowAdapter.Item.of("返回首页", ""));
        this.finishedAdapter.setItems(this.finishedItems);
        this.finishedBlurb.setText((CharSequence)this.buildBlurb());
        this.hideAllLayers();
        this.finishedBox.setVisibility(0);
        this.state = 4;
        this.finishedList.setFocusableInTouchMode(true);
        this.finishedList.setSelection(0);
        this.finishedList.requestFocus();
        this.finishedList.requestFocusFromTouch();
        this.finishedList.setOnItemClickListener(new AdapterView.OnItemClickListener(){

            public void onItemClick(AdapterView<?> adapterView, View view, int n, long l) {
                adapterView.setSelection(n);          // P75：黑框跟随鼠标点击
                TextReaderActivity.this.onFinishedPick(n);
            }
        });
    }

    private void closeFinished() {
        this.hideAllLayers();
        this.state = 0;
        this.readerView.invalidate();
        Perf.invalidated();      // P77：invalidate 打点
    }

    private void onFinishedPick(int n) {
        switch (n) {
            case 0: {
                this.returnToShelf();
                break;
            }
            case 1: {
                this.closeFinished();
                break;
            }
            default: {
                this.returnHome();
            }
        }
    }

    /** 读完页结语：按篇幅分短/中/长篇 + 卷章统计 + 首末章名 + 用时 + 读完时间 */
    private String buildBlurb() {
        if (this.cbzMode) {
            return this.buildCbzBlurb();     // P7：画册不按字数/卷章说，按页数说
        }
        StringBuilder stringBuilder = new StringBuilder();
        int n = this.text.length();
        String string = n < 20000 ? "短篇" : (n < 150000 ? "中篇" : "长篇");
        stringBuilder.append("这本书约 ").append(n).append(" 字");
        if (!this.toc.isEmpty()) {
            int n2 = 0;
            int n3 = 0;
            for (int i = 0; i < this.toc.size(); ++i) {
                if (this.toc.get((int)i).level <= 1) {
                    ++n2;
                    continue;
                }
                if (this.toc.get((int)i).level != 2) continue;
                ++n3;
            }
            if (n2 > 0) {
                stringBuilder.append("，共 ").append(n2).append(" 卷 ").append(n3).append(" 章");
            } else {
                stringBuilder.append("，共 ").append(this.toc.size()).append(" 节");
            }
        }
        stringBuilder.append("，按篇幅算属于").append(string).append("。\n\n");
        if (!this.toc.isEmpty()) {
            stringBuilder.append("你从「").append(this.toc.get((int)0).title).append("」一路读到「").append(this.toc.get((int)(this.toc.size() - 1)).title).append("」。\n\n");
        }
        stringBuilder.append(this.tailWord()).append("\n\n");
        stringBuilder.append("本次阅读用了 ").append(this.readMinutes()).append(" 分钟。");
        if (this.cfg.finishedAt > 0L) {
            stringBuilder.append("读完时间：").append(TextReaderActivity.fmtTime(this.cfg.finishedAt)).append("。");
        }
        return stringBuilder.toString();
    }

    /** CBZ 读完页的结语：页码 + 首末页名 + 用时（字数/卷章那套对画册没有意义） */
    private String buildCbzBlurb() {
        StringBuilder stringBuilder = new StringBuilder();
        int n = this.cbz == null ? 0 : this.cbz.count();
        stringBuilder.append("这本画册共 ").append(n).append(" 页，已经全部看完。\n\n");
        if (n > 0) {
            stringBuilder.append("从「").append(this.cbz.pageName(0)).append("」一直到「")
                    .append(this.cbz.pageName(n - 1)).append("」。\n\n");
        }
        stringBuilder.append(n <= 20 ? "总共也没几页，随手就能再翻一遍。"
                : "图多的书慢慢看，翻回去也不费事。").append("\n\n");
        stringBuilder.append("本次阅读用了 ").append(this.readMinutes()).append(" 分钟。");
        if (this.cfg.finishedAt > 0) {
            stringBuilder.append("看完时间：").append(fmtTime(this.cfg.finishedAt)).append("。");
        }
        return stringBuilder.toString();
    }

    private String tailWord() {
        String string;
        if (!(this.toc.isEmpty() || (string = this.toc.get((int)(this.toc.size() - 1)).title).indexOf("终章") < 0 && string.indexOf("尾声") < 0 && string.indexOf("大结局") < 0 && string.indexOf("后记") < 0)) {
            return "故事在「" + string + "」收尾，该合上书了。";
        }
        int n = this.text.length();
        if (n < 20000) {
            return "一口气就能读完，也可以再翻一遍。";
        }
        if (n < 150000) {
            return "篇幅正好一个下午。";
        }
        return "这么长的书能读完，不容易。";
    }

    private long readMinutes() {
        long l;
        long l2 = System.currentTimeMillis() - this.openedAt;
        if (l2 < 0L) {
            l2 = 0L;
        }
        return (l = l2 / 60000L) < 1L ? 1L : l;
    }

    private static String fmtTime(long l) {
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date(l));
        }
        catch (Throwable throwable) {
            return "";
        }
    }

    /** 老进度兜底：从 BookState 读百分比（位置以字符偏移为准，百分比只是估算） */
    /**
     * 段落之间只保留一个换行。很多书的正文（尤其是 EPUB 里抽出来的）段落之间是空行，
     * 渲染出来就是整整一行空白 —— 又乱又浪费版面。统一收敛成一个换行，
     * 段落间距交给「段间距」设置（Kindle 预设 = 0，用首行缩进区分段落）。
     */
    private static String normalizeParagraphs(String s) {
        return TxtText.normalizeParagraphs(s);   // P23：实现已提到 TxtText（EPUB/TXT 拼接时就要用）
    }

    private int[] loadProgress(String string) {
        BookState bookState = BookState.get(string);
        return new int[]{bookState.percent, bookState.offset > 0 ? bookState.offset : -1};
    }

    private int loadPercent(String string) {
        return BookState.get((String)string).percent;
    }

    private int pageForPercent(int n) {
        if (n <= 0 || this.text.length() == 0) {
            return 0;
        }
        return this.pageForOffset((int)((double)this.text.length() * ((double)n / 100.0)));
    }

    /** 下一页：CBZ 换图（末页再翻 → 读完页），正文翻页（末页再翻 → 读完页） */
    // P56：章节刷新发现系统已有（nextPage 的"Kindle 质感"分支），无需新增方法

    private void nextPage() {
        if (this.cbzMode) {
            if (this.cbz != null && this.cbzIndex + 1 < this.cbz.count()) {
                ++this.cbzIndex;
                if (this.cbz != null) {
                    this.cbz.release();
                }
                this.saveCfg();
                this.ensureLayout();
            } else {
                this.openFinished();
            }
            return;
        }
        this.ensurePageStarts(this.page + 1);
        if (this.page + 1 < this.pageStarts.size()) {
            ++this.page;
            this.ensureLayout();
            if (this.isChapterPageStart(this.currentOffset())) {
                // Kindle 质感：翻到新一章第一页时整屏刷新一次（清掉上一章的残影）
                RefreshController.fullRefresh(this);
            }
            this.countTurn();      // P10：连翻几页就自动进沉浸
            this.startBgPaging();  // P16：翻到哪补算到哪（有界预取）
            // P5：开了「自动重绘」才动，默认关；P7：漫画图片残影重，CBZ 下每翻一页就整屏重画一次
            this.refresher.onPageTurn(this, this.cbzMode ? 1 : 0);
        } else {
            this.openFinished();
        }
    }

    private void prevPage() {
        if (this.cbzMode) {
            if (this.cbzIndex > 0) {
                --this.cbzIndex;
                if (this.cbz != null) {
                    this.cbz.release();
                }
                this.saveCfg();
                this.ensureLayout();
            }
            return;
        }
        if (this.page > 0) {
            --this.page;
            this.ensureLayout();
            if (this.isChapterPageStart(this.currentOffset())) {
                // P56：翻回章首页也整屏刷新（与 nextPage 对称）
                RefreshController.fullRefresh(this);
            }
            this.countTurn();
            this.refresher.onPageTurn(this);
        }
    }

    @Override
    /** KeyRouter 的动作入口：各页面（正文/菜单/目录/设置/读完页）按状态分发 */
    public boolean onAction(int n) {
        Perf.key();      // P77：按键入口打点（"按下 → 排版/首帧"的计时起点；与 onKeyDown 同一次按键，误差 ≤1ms）
        if (this.state == 0) {
            if (this.markMode) {
                // P56 字级标注：方向键=移动文字光标（上下换行同行取最近列）；确定=开始/结束；
                // 起点==光标再按确定=取消起点；25 秒无操作自动退出（非按键出口，不违反五键铁律）。
                if (n == KeyRouter.UP) {
                    this.moveCaret(0, -1);
                    return true;
                }
                if (n == KeyRouter.DOWN) {
                    this.moveCaret(0, 1);
                    return true;
                }
                if (n == KeyRouter.LEFT) {
                    this.moveCaret(-1, 0);
                    return true;
                }
                if (n == KeyRouter.RIGHT) {
                    this.moveCaret(1, 0);
                    return true;
                }
                if (n == KeyRouter.OK) {
                    this.markOk();
                    return true;
                }
                if (n == KeyRouter.BACK) {
                    this.exitMarkMode();
                    return true;
                }
                return true;
            }
            switch (n) {
                case 3: 
                case 7: {
                    this.prevPage();
                    return true;
                }
                case 4: 
                case 8: {
                    this.nextPage();
                    return true;
                }
                case 1: {
                    this.openToc();
                    return true;
                }
                case 2: 
                case 5: {
                    this.openMenu(false);
                    return true;
                }
            }
            return false;
        }
        if (this.state == 3) {
            int n2 = this.settingList.getSelectedItemPosition();
            if (n2 < 0) {
                n2 = 0;
            }
            if (n == 3) {
                this.adjustRow(n2, -1);
                return true;
            }
            if (n == 4) {
                this.adjustRow(n2, 1);
                return true;
            }
            if (n == 5) {
                this.activateRow(n2);
                return true;
            }
        }
        return false;
    }

    /**
     * 按键语义（KeyRouter 已经把物理键收敛成中性动作，这里只按状态解释）：
     *   正文：右/下/PageDown/空格 = 下一页，左/上/PageUp = 上一页，确定 = 菜单，W=目录，S=菜单
     *   菜单：上下选、确定执行、返回 = 继续阅读（返回键叫出来的菜单再按返回 = 回书架）
     *   目录：上下选、确定跳转、返回 = 回菜单；设置：左右调值、确定切换、返回 = 保存并退出
     */
    /**
     * 全局按键翻译（P13）：WASD/G/H/空格 先翻成标准方向键再交给系统分发 ——
     * 目录、菜单、详情弹窗、列表这些"框架控件"只认 DPAD_*，
     * 之前只有自绘界面能吃 WASD，所以那些界面按 WASD 没反应。
     * 正在输入文字（EditText 有焦点）时不翻译，避免把字母吃掉。
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent keyEvent) {
        int n = keyEvent.getKeyCode();
        int n2 = KeyRouter.asStandardKey(n);
        android.view.View view = this.getCurrentFocus();
        if (n2 != n && !(view instanceof android.widget.EditText)) {
            // 注意：不能"造一个新 KeyEvent 丢给 super.dispatchKeyEvent" —— 实测框架里的列表
            // 收到这种合成事件不会走选中导航（真方向键能走、合成的不能）。所以直接调用
            // 焦点控件的按键处理，再退到本 Activity 的状态机，最后才兜底给框架。
            boolean bl = keyEvent.getAction() == KeyEvent.ACTION_DOWN;
            if (view != null && (bl ? view.onKeyDown(n2, keyEvent) : view.onKeyUp(n2, keyEvent))) {
                return true;
            }
            if (bl ? this.onKeyDown(n2, keyEvent) : this.onKeyUp(n2, keyEvent)) {
                return true;
            }
            KeyEvent keyEvent2 = new KeyEvent(keyEvent.getDownTime(), keyEvent.getEventTime(),
                    keyEvent.getAction(), keyEvent.getRepeatCount(), n2, keyEvent.getMetaState(),
                    keyEvent.getDeviceId(), keyEvent.getScanCode());
            return super.dispatchKeyEvent(keyEvent2);
        }
        return super.dispatchKeyEvent(keyEvent);
    }

    public boolean onKeyDown(int n, KeyEvent keyEvent) {
        Perf.key();      // P77：按键入口打点（KeyRouter 之后会立刻再打一次，同一次按键，误差 ≤1ms）
        if ((this.state == 0 || this.state == 3) && KeyRouter.dispatch(this, n)) {
            return true;
        }
        if (this.state == 4) {
            if (n == 4) {
                this.returnToShelf();
                return true;
            }
            // 5 键操作：读完页上下也循环（与目录/设置页一致，首行往上 = 末行「返回首页」）
            if (n == 19 || n == 20) {
                int fpos = this.finishedList.getSelectedItemPosition();
                if (fpos < 0) {
                    fpos = 0;
                }
                int fsize = this.finishedItems.size();
                if (fsize > 0) {
                    if (n == 19) {
                        this.finishedList.setSelection(fpos <= 0 ? fsize - 1 : fpos - 1);
                    } else {
                        this.finishedList.setSelection(fpos >= fsize - 1 ? 0 : fpos + 1);
                    }
                }
                return true;
            }
            return super.onKeyDown(n, keyEvent);
        }
        if (this.state == 3) {
            int n2 = this.settingList.getSelectedItemPosition();
            if (n2 < 0) {
                n2 = 0;
            }
            switch (n) {
                case 4: {
                    this.closeSettings();
                    return true;
                }
                case 19: {
                    // 5 键操作：上下循环 —— 首行再往上 = 末行「← 返回阅读」
                    int size = this.settingItems.size();
                    if (size <= 0) {
                        return true;
                    }
                    this.settingList.setSelection(n2 <= 0 ? size - 1 : n2 - 1);
                    return true;
                }
                case 20: {
                    int size = this.settingItems.size();
                    if (size <= 0) {
                        return true;
                    }
                    this.settingList.setSelection(n2 >= size - 1 ? 0 : n2 + 1);
                    return true;
                }
                case 21: 
                case 92: {
                    this.adjustRow(n2, -1);
                    return true;
                }
                case 22: 
                case 93: {
                    this.adjustRow(n2, 1);
                    return true;
                }
                case 23: 
                case 66: {
                    this.activateRow(n2);
                    return true;
                }
            }
            return super.onKeyDown(n, keyEvent);
        }
        if (this.state == 2) {
            if (n == 4) {
                this.closeToc();          // 返回键：回阅读菜单（与目录页提示一致）
                return true;
            }
            int tocPos = this.tocList.getSelectedItemPosition();
            if (tocPos < 0) {
                tocPos = 0;
            }
            if (n == 19) {                // 5 键操作：首行再往上 = 末行「← 返回阅读」
                this.tocList.setSelection(tocPos <= 0 ? Math.max(0, this.tocItems.size() - 1)
                        : tocPos - 1);
                return true;
            }
            if (n == 20) {
                this.tocList.setSelection(tocPos >= this.tocItems.size() - 1 ? 0 : tocPos + 1);
                return true;
            }
            return super.onKeyDown(n, keyEvent);
        }
        if (this.state == 1) {
            if (n == 4) {
                if (this.menuOpenedByBack) {
                    this.returnToShelf();
                } else {
                    this.closeMenu();
                }
                return true;
            }
            return super.onKeyDown(n, keyEvent);
        }
        switch (n) {
            case 22: 
            case 62: 
            case 93: {
                this.nextPage();
                return true;
            }
            case 21: 
            case 92: {
                this.prevPage();
                return true;
            }
            case 19: {
                this.menuOpenedByBack = false;   // P84：UP 叫出的目录，BACK 链到菜单后=继续阅读
                this.openToc();
                return true;
            }
            case 20: {
                this.openMenu(false);
                return true;
            }
            case 23: 
            case 66: {
                this.openMenu(false);
                return true;
            }
            case 4: {
                this.menuOpenedByBack = true;    // P84：BACK 叫出的目录→菜单，再按返回=回书架
                this.openToc();                  //      （修复：标记没设 → 目录→菜单→BACK 退化成
                return true;                     //       closeMenu，阅读器↔目录↔菜单死循环出不去）
            }
        }
        return super.onKeyDown(n, keyEvent);
    }

    protected void onPause() {
        super.onPause();
        Current.clear(this);             // P83：HTTP 遥控只认前台页面
        this.saveCfg();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Current.set(this);               // P83：HTTP 遥控注入目标 = 前台页面
    }

    protected void onStop() {
        super.onStop();
        this.saveCfg();
    }

    protected void onDestroy() {
        super.onDestroy();
        Perf.dump("exit");               // P77：退出阅读汇总一次（帧数/慢帧/各项耗时）
        if (Perf.BITMAP) {
            PageBitmapCache.release();   // P77 BITMAP：退出阅读 → 整页位图缓存连池一起回收
        }
        if (this.cbz != null) {
            this.cbz.close();
        }
    }

    private static final class FirstLineIndentSpan
    extends ReplacementSpan {
        private final int indent;

        FirstLineIndentSpan(int n) {
            this.indent = n;
        }

        public int getSize(Paint paint, CharSequence charSequence, int n, int n2, Paint.FontMetricsInt fontMetricsInt) {
            return this.indent + (int)Math.ceil(paint.measureText(charSequence, n, n2));
        }

        public void draw(Canvas canvas, CharSequence charSequence, int n, int n2, float f, int n3, int n4, int n5, Paint paint) {
            canvas.drawText(charSequence, n, n2, f + (float)this.indent, (float)n4, paint);
        }
    }

    private final class ReaderView
    extends View {
        ReaderView(Context context) {
            super(context);
            this.setBackgroundColor(-1);
        }

        protected void onSizeChanged(int n, int n2, int n3, int n4) {
            super.onSizeChanged(n, n2, n3, n4);
            if (n <= 0 || n2 <= 0) {
                return;
            }
            boolean bl = TextReaderActivity.this.updateMargins(n, n2);
            if (n == TextReaderActivity.this.lastWidth && n2 == TextReaderActivity.this.lastHeight && TextReaderActivity.this.paginationReady && !bl) {
                return;
            }
            int n5 = TextReaderActivity.this.paginationReady ? TextReaderActivity.this.currentOffset() : -1;
            TextReaderActivity.this.lastWidth = n;
            TextReaderActivity.this.lastHeight = n2;
            TextReaderActivity.this.repaginate(n5);
        }

        protected void onDraw(Canvas canvas) {
            Perf.drawBegin();       // P77：单帧耗时起点（同时记录 invalidate → onDraw 的帧延迟）
            super.onDraw(canvas);
            if (TextReaderActivity.this.cbzMode) {
                TextReaderActivity.this.drawCbzPage(canvas);
                Perf.drawEnd();
                return;
            }
            if (TextReaderActivity.this.pageLayout == null) {
                Perf.drawEnd();
                return;
            }
            // ---- P77 BITMAP（默认关）：整页位图预栅格化 ----
            // 命中缓存 → 只 drawBitmap；未命中 → 现场渲染进缓存再贴。
            // "可缓存内容" = 正文 + 高光带；标记光标/标注预览每次都变，**必须画在缓存之上**。
            // 关掉时不进这个分支，一行都不多走，绘制路径与改造前逐行一致。
            android.graphics.Bitmap pageBmp = null;
            if (Perf.BITMAP) {
                String pkey = TextReaderActivity.this.pageBitmapKey();
                PageBitmapCache.setSize(TextReaderActivity.this.readerView.getWidth(),
                        TextReaderActivity.this.readerView.getHeight());
                pageBmp = PageBitmapCache.get(pkey);
                if (pageBmp == null) {
                    android.graphics.Bitmap nb = PageBitmapCache.begin(pkey);
                    if (nb != null) {
                        try {
                            android.graphics.Canvas c2 = new android.graphics.Canvas(nb);
                            c2.drawColor(android.graphics.Color.WHITE);
                            c2.save();
                            c2.translate((float) TextReaderActivity.this.padX, (float) TextReaderActivity.this.padTop);
                            TextReaderActivity.this.drawHighlightBands(c2);   // 高光带属于可缓存内容
                            TextReaderActivity.this.drawPage(c2);
                            c2.restore();
                            PageBitmapCache.commit(pkey);
                            pageBmp = nb;
                        } catch (Throwable t) {
                            PageBitmapCache.abort();      // 渲染失败 → 放弃 pending，退化到原路径
                            pageBmp = null;
                        }
                    } else {
                        PageBitmapCache.abort();
                    }
                }
            }
            canvas.save();
            canvas.translate((float)TextReaderActivity.this.padX, (float)TextReaderActivity.this.padTop);
            if (pageBmp != null) {
                // 位图按 View 坐标生成（含 padX/padTop 平移），这里先退回 View 原点再贴
                canvas.drawBitmap(pageBmp, (float)(-TextReaderActivity.this.padX),
                        (float)(-TextReaderActivity.this.padTop), null);
                TextReaderActivity.this.drawMarkPreview(canvas);          // 每次在变 → 画在缓存之上
            } else {
                // 原路径（BITMAP 关 / 取不到位图时的退化路径）——顺序与改造前完全一致
                TextReaderActivity.this.drawHighlightBands(canvas);
                TextReaderActivity.this.drawMarkPreview(canvas);
                TextReaderActivity.this.drawPage(canvas);
            }
            TextReaderActivity.this.drawMarkCursor(canvas);
            canvas.restore();
            // P22 排版调试模式：屏幕上直接覆盖显示（白底黑字，不接 adb 也能看）
            String info = TextReaderActivity.this.debugInfo;
            // P77 OVERLAY：把埋点数字也画上去（沿用同一套自绘文字风格）
            if (Perf.OVERLAY) {
                info = info == null ? Perf.overlay() : (info + "\n" + Perf.overlay());
            }
            if (info != null) {
                TextPaint p = TextReaderActivity.this.newPaint();
                p.setTextSize(TextReaderActivity.this.cfg.fontSize * 0.6f);
                p.setColor(0xFF000000);
                p.setStyle(Paint.Style.FILL);
                p.setFakeBoldText(true);
                String[] ls = info.split("\n");
                float lh = p.getTextSize() * 1.25f;
                float bw = 0f;
                for (String s : ls) {
                    bw = Math.max(bw, p.measureText(s));
                }
                android.graphics.Paint bg = new android.graphics.Paint();
                bg.setColor(0xFFFFFFFF);
                bg.setStyle(android.graphics.Paint.Style.FILL);
                canvas.drawRect(2f, 2f, bw + 12f, lh * ls.length + 8f, bg);
                float y = 6f;
                for (String s : ls) {
                    y += lh;
                    canvas.drawText(s, 6f, y, p);
                }
            }
            Perf.drawEnd();
        }
    }
}
