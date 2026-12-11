package com.jdread.elderhome;

import android.content.BroadcastReceiver;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * JDRead OS 桌面 v6 —— 系统 UI 重构版
 *
 * 与 v5 的区别（本轮重构的核心）：
 *   1) 统一 UI 规范：所有页面走 Ui/ListPage，字号等级、间距、黑框按钮、列表左右两列全部一致
 *   2) 设置中心分组：设置 → 网络 / 阅读设置 / 设备设置 / 系统设置 → 二级页
 *   3) 统一返回逻辑：页面栈管理，返回键逐级返回（首页再按返回不做事）；
 *      页面上不放任何「返回」按钮，杜绝顶部+底部两个返回同时出现
 *   4) WiFi、前光、电池、息屏、时间、存储、关于、高级设置全部自研，不再调用任何系统界面或第三方 App
 *   5) 书架：左书名（过长省略）/ 中作者 / 右进度固定宽度；确定键打开原地详情层
 *   6) 没有 AlertDialog、没有系统设置页面、没有第三方亮度 App
 */
public class HomeActivity extends Activity {

    public static final String EXTRA_SCREEN = "screen";
    public static final String SCREEN_LIBRARY = "library";

    private static final String ROOT_DIR = "/sdcard";
    private static final String GDOS_DIR = "/sdcard/.gdos";

    private static final String P_HOME = "home";
    private static final String P_LIBRARY = "library";
    private static final String P_TRANSFER = "transfer";
    private static final String P_FILES = "files";
    private static final String P_SETTINGS = "settings";
    private static final String P_NET = "net";
    private static final String P_WIFI = "wifi";
    private static final String P_BLUETOOTH = "bluetooth";
    private static final String P_DISPLAY = "display";
    private static final String P_READING = "reading";

    // P72：息屏省电策略会把蓝牙关掉（复现确认）——亮屏时自动恢复蓝牙（翻页器保活）
    // P73：HID 断连后 4.4 栈的 LE 状态机会卡死（"cannot start new connection"）——
    //      监听 ACL 断连，自动执行 蓝牙关→开 循环清状态，翻页器即可回连（60 秒节流防死循环）
    private long lastBtCycleMs = 0L;
    private volatile boolean btCycling = false;
    private final BroadcastReceiver btKeepAlive = new BroadcastReceiver() {
        public void onReceive(Context context, Intent intent) {
            String act = intent.getAction();
            if (Intent.ACTION_SCREEN_ON.equals(act)) {
                try {
                    android.bluetooth.BluetoothAdapter ba = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
                    if (ba != null && !ba.isEnabled()) {
                        ba.enable();
                    }
                } catch (Throwable t) {
                    // ignore
                }
            } else if (android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(act)
                    || android.bluetooth.BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(act)) {
                // P74：HID 断连 或 配对失败（BOND_NONE）→ 自动 关/开 蓝牙循环（清 LE 状态机残留）
                //     根因（日志实锤）：LE 状态机卡在 state 2 → "cannot start new connection"，
                //     只有 蓝牙关/开 能清；这里自动做，用户重试一次即可连上。
                if (android.bluetooth.BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(act)) {
                    android.bluetooth.BluetoothDevice d = intent.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE);
                    int st = intent.getIntExtra(android.bluetooth.BluetoothDevice.EXTRA_BOND_STATE, -1);
                    if (d == null || st != android.bluetooth.BluetoothDevice.BOND_NONE) {
                        return;   // 只处理配对失败
                    }
                }
                long now = android.os.SystemClock.elapsedRealtime();
                if (!btCycling && now - lastBtCycleMs > 10000L) {
                    lastBtCycleMs = now;
                    btCycling = true;
                    new Thread(new Runnable() {
                        public void run() {
                            try {
                                Thread.sleep(5000L);
                                android.bluetooth.BluetoothAdapter ba = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
                                if (ba != null) {
                                    ba.disable();
                                    Thread.sleep(4000L);
                                    ba.enable();
                                }
                            } catch (Throwable t) {
                                // ignore
                            } finally {
                                btCycling = false;
                            }
                        }
                    }).start();
                }
            }
        }
    };
    private static final String P_FONT = "font";
    private static final String P_LAYOUT = "layout";
    private static final String P_PAGETURN = "pageturn";
    private static final String P_TOCCFG = "toccfg";
    private static final String P_REFRESH = "refresh";
    private static final String P_POWER = "power";
    private static final String P_LIGHT = "light";
    private static final String P_POSTERS = "posters";
    /** P34 保留：系统息屏超时候选档位（电源页「息屏时间」用） */
    private static final int[] SLEEP_CHOICES = new int[] { 30000, 60000, 120000, 300000, 600000, 1800000, -1 };
    private static final String[] SLEEP_NAMES = new String[] {
            "30 秒", "1 分钟", "2 分钟", "5 分钟", "10 分钟", "30 分钟", "永不" };
    private static final String P_BATTERY = "battery";
    private static final String P_TIME = "time";
    private static final String P_SYSTEM = "system";
    private static final String P_ABOUT = "about";
    private static final String P_STORAGE = "storage";
    private static final String P_ADVANCED = "advanced";

    private static final int[] REFRESH_CHOICES = new int[] { 5, 10, 15, 20, 30, 50 };

    private FrameLayout content;
    private FrameLayout overlayLayer;
    private final Map<String, Page> cache = new HashMap<String, Page>();
    private final Deque<Page> stack = new ArrayDeque<Page>();
    private Page current;

    private HttpShareServer share;
    private List<Book> books = new ArrayList<Book>();
    private File currentDir = new File(ROOT_DIR);
    private Book detailBook;
    private int detailFocus = 0;
    private Button detailActionA, detailActionB;

    private long lastClickAt = 0L;
    private String armedKey = "";
    private long armedAt = 0L;

    // ================= 生命周期 =================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // P71：启动时自动开蓝牙（蓝牙翻页器需要；蓝牙关闭状态下 getBondedDevices 返回空集，
        // 所以无条件 enable——墨水屏设备蓝牙 idle 功耗可忽略）
        try {
            android.bluetooth.BluetoothAdapter ba = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (ba != null && !ba.isEnabled()) {
                ba.enable();   // 静默 enable（BLUETOOTH_ADMIN 权限，无弹窗）
            }
        } catch (Throwable t) {
            // 无蓝牙模块/权限不足都静默忽略
        }
        // P72：亮屏自动恢复蓝牙（息屏时系统省电策略关蓝牙，亮屏救回——翻页器保活）
        try {
            android.content.IntentFilter f = new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_ON);
            f.addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED);
            f.addAction(android.bluetooth.BluetoothDevice.ACTION_BOND_STATE_CHANGED);
            registerReceiver(this.btKeepAlive, f);
        } catch (Throwable t) {
            // ignore
        }

        // P73：常驻注册 INPUT_DEVICE profile——4.4 的 HID Host 只在有应用持有该 proxy 时
        // 监听 HID 回连（之前只在蓝牙页注册，退出蓝牙页后翻页器重连无人接收 → 慢闪连不上）
        try {
            android.bluetooth.BluetoothAdapter.getDefaultAdapter().getProfileProxy(this,
                    new android.bluetooth.BluetoothProfile.ServiceListener() {
                        public void onServiceConnected(int profile, android.bluetooth.BluetoothProfile proxy) {
                        }

                        public void onServiceDisconnected(int profile) {
                        }
                    }, 4);   // BluetoothProfile.INPUT_DEVICE（4.4 是 @hide 常量，值=4）
        } catch (Throwable t) {
            // ignore
        }
        // P85c：后台预热字体+字形（原本发生在进书第一页的 onDraw 里 = "按确定等一秒"的大头）
        FontStore.warmAsync(AppSettings.getInt("typeface", 1),
                AppSettings.getInt("fontSize", 44));

        share = new HttpShareServer(new File(Environment.getExternalStorageDirectory(), "Books"),
                new HttpShareServer.Log() {
                    public void onLine(String line) {
                        runOnUiThread(new Runnable() {
                            public void run() {
                                refreshBooks();
                            }
                        });
                    }
                });
        // P83：HTTP 遥控 —— 把 /key 收到的键码注入前台页面（走 activity.dispatchKeyEvent，
        //      两个 Activity 的 dispatchKeyEvent 已为合成按键写好兼容路径，框架列表能正常导航）
        share.setKeys(new HttpShareServer.Keys() {
            public void press(final int code) {
                final android.app.Activity a = Current.get();
                if (a == null) {
                    return;                       // 没有前台页面（息屏/过渡）→ 丢弃
                }
                a.runOnUiThread(new Runnable() {
                    public void run() {
                        try {
                            a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
                            a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
                        } catch (Throwable t) {
                            // ignore
                        }
                    }
                });
            }
        });
        // P83：服务随 App 常驻（手机浏览器/蓝牙翻页器中转随时可用）；不想开就设 remote_http=0
        if (AppSettings.getBool("http_auto", true)) {
            try {
                share.start();
            } catch (Throwable t) {
                // 端口被占等情况：传书页里还能手动再开
            }
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);
        content = new FrameLayout(this);
        overlayLayer = new FrameLayout(this);
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(overlayLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        refreshBooks();
        current = build(P_HOME);
        content.addView(current.view());
        current.onShow();
        // P5：ACTION_SCREEN_ON/OFF 只能动态注册（manifest 收不到），息屏关前光 / 唤醒恢复亮度都在这里挂
        // 白屏自愈（阶段25§9）：全新实例首帧绘制后做一次整屏重绘。
        // 实测面板在「阅读器退出→桌面」转换后会失同步（EPD 推了 partial 但面板不认，持续白屏），
        // 只有整屏刷新能复位。
        // WP-C：这里原本 700ms 刷一次、onWindowFocusChanged 350ms 又刷一次，冷启动时会连着整屏刷两遍
        // （能明显看到两下黑闪/闪动）。现在两条路径共用 refreshWindowOnce()，一个窗口生命周期内只刷一次，
        // 谁先到谁做（首次打开通常是 focus 的 350ms 先到，700ms 这条自动跳过）。
        getWindow().getDecorView().postDelayed(new Runnable() {
            public void run() {
                refreshWindowOnce();
            }
        }, 700);
        RemoteMirror.attach(this);      // P80：USB 遥控用的远程镜像（界面一变就推一张小图给 PC）
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && !hadWindowFocus) {
            // 从阅读器/弹窗回来或亮屏时，窗口刚被重新暴露，墨水屏面板常停在白帧/旧帧。
            // 这是一次功能性重绘（把面板拉回来），不是残影意义上的自动全刷。
            // 与 onCreate 的 700ms 重绘合并，见 refreshWindowOnce()。
            getWindow().getDecorView().postDelayed(new Runnable() {
                public void run() {
                    refreshWindowOnce();
                }
            }, 350);
        }
        if (!hasFocus) {
            windowRefreshDone = false;   // 失焦（进阅读器/弹窗）后重新允许「回到前台时刷一次」
        }
        hadWindowFocus = hasFocus;
    }

    private boolean hadWindowFocus = false;
    /** 本次窗口生命周期内是否已经整屏刷过：合并 onCreate(700ms) 与 onWindowFocusChanged(350ms)，避免连续刷两遍 */
    private boolean windowRefreshDone = false;

    /** 合并后的「进入/回到本页强制刷一次」：一个窗口生命周期只做一次，先试 EPD 通道、失败走铺黑兜底。 */
    private void refreshWindowOnce() {
        if (windowRefreshDone) {
            return;
        }
        windowRefreshDone = true;
        RefreshController.forceFullRefresh(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // 阅读器的「返回书架」用 CLEAR_TOP|SINGLE_TOP 复用本实例并带 screen=library extra；
        // 不 setIntent 的话 getIntent() 一直是创建时的旧 intent，onResume 里的 extra 会被静默丢弃，
        // 结果就是从首页进书再返回书架时落回首页而不是书库。
        setIntent(intent);
    }

    @Override
    protected void onPause() {
        super.onPause();
        Current.clear(this);             // P83：HTTP 遥控只认前台页面
    }

    @Override
    protected void onResume() {
        super.onResume();
        Current.set(this);               // P83：HTTP 遥控注入目标 = 前台页面
        refreshBooks();
        String screen = null;
        try {
            screen = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_SCREEN);
            if (screen != null) {
                getIntent().removeExtra(EXTRA_SCREEN);
            }
        } catch (Throwable t) {
            // ignore
        }
        if (SCREEN_LIBRARY.equals(screen)) {
            goHome();
            open(P_LIBRARY);
        }
        if (current != null) {
            current.onShow();
        }
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(this.btKeepAlive);
        } catch (Throwable t) {
            // ignore
        }
        if (isFinishing() && share != null) {
            share.stop();
        }
        super.onDestroy();
    }

    private void refreshBooks() {
        books = Shelf.load(300);      // P7：自建书架（不再读京东数据库快照 books.db）
    }

    // ================= 页面栈：统一返回 =================

    Page currentPage() {
        return current;
    }

    private Page build(String id) {
        if (cache.containsKey(id)) {
            Page p = cache.get(id);
            if (p != null) {
                return p;
            }
        }
        Page p = create(id);
        if (p instanceof ListPage && !P_HOME.equals(id)) {
            // 5 键操作：每个二级/三级列表页首行都是「← 返回上一级」（没有返回键也能退出）
            ((ListPage) p).installBack(new Runnable() {
                public void run() {
                    back();
                }
            });
        }
        if (p != null && isCacheable(id)) {
            cache.put(id, p);
        }
        return p;
    }

    private boolean isCacheable(String id) {
        return P_HOME.equals(id) || P_SETTINGS.equals(id) || P_SYSTEM.equals(id);
    }

    private Page create(String id) {
        if (P_HOME.equals(id)) {
            return buildHome();
        }
        if (P_LIBRARY.equals(id)) {
            return buildLibrary();
        }
        if (P_TRANSFER.equals(id)) {
            return buildTransfer();
        }
        if (P_FILES.equals(id)) {
            return buildFiles(currentDir);
        }
        if (P_SETTINGS.equals(id)) {
            return buildSettingsHub();
        }
        if (P_NET.equals(id)) {
            return buildNetHub();
        }
        if (P_WIFI.equals(id)) {
            return new WifiPage(this);
        }
        if (P_BLUETOOTH.equals(id)) {
            return new BluetoothPage(this);
        }
        if (P_DISPLAY.equals(id)) {
            return buildDisplayHub();
        }
        if (P_READING.equals(id)) {
            return buildReadingHub();
        }
        if (P_FONT.equals(id)) {
            return buildFontPage();
        }
        if (P_LAYOUT.equals(id)) {
            return buildLayoutPage();
        }
        if (P_PAGETURN.equals(id)) {
            return buildPageTurnPage();
        }
        if (P_TOCCFG.equals(id)) {
            return buildTocConfigPage();
        }
        if (P_REFRESH.equals(id)) {
            return buildRefreshPage();
        }
        if (P_POSTERS.equals(id)) {
            return buildPostersPage();
        }
        if (P_POWER.equals(id)) {
            return buildPowerPage();
        }
        if (P_LIGHT.equals(id)) {
            return new LightPage(this);
        }
        if (P_BATTERY.equals(id)) {
            return buildBattery();
        }
        if (P_TIME.equals(id)) {
            return buildTime();
        }
        if (P_SYSTEM.equals(id)) {
            return buildSystemHub();
        }
        if (P_ABOUT.equals(id)) {
            return buildAbout();
        }
        if (P_STORAGE.equals(id)) {
            return buildStorage();
        }
        if (P_ADVANCED.equals(id)) {
            return buildAdvanced();
        }
        return null;
    }

    /** 进入下一级页面（把当前页压栈） */
    void open(String id) {
        Page p = build(id);
        if (p == null) {
            return;
        }
        pushPage(p);
    }

    /** 直接压入一个现成的页面（WiFi 密码页这类临时页用） */
    void pushPage(Page p) {
        if (current != null) {
            hide(current);
            stack.push(current);
        }
        show(p);
    }

    /** 返回上一级；已在首页就什么都不做 */
    void back() {
        if (overlayLayer.getChildCount() > 0) {
            closeDetail();
            return;
        }
        if (stack.isEmpty()) {
            return;
        }
        hide(current);
        Page p = stack.pop();
        show(p);
    }

    private void goHome() {
        while (!stack.isEmpty()) {
            stack.pop();
        }
        if (current != null) {
            hide(current);
        }
        show(build(P_HOME));
    }

    private void show(Page p) {
        current = p;
        content.removeAllViews();
        content.addView(p.view());
        p.onShow();
    }

    private void hide(Page p) {
        if (p instanceof WifiPage) {
            ((WifiPage) p).onHide();
        }
    }

    // ================= 按键 =================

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
            // 不能"造一个新 KeyEvent 丢给 super.dispatchKeyEvent"：框架里的列表收到合成事件
            // 不会走选中导航（真方向键能走、合成的不能）。直接调用焦点控件与本页的按键处理。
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

    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (overlayLayer.getChildCount() > 0) {
            return onDetailKey(keyCode);
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            back();
            return true;
        }
        if (current != null && current.onKey(keyCode, event)) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (overlayLayer.getChildCount() > 0) {
            return true;
        }
        if (current != null && current.onKeyUp(keyCode, event)) {
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    // ================= 首页 =================

    private Page buildHome() {
        final LinearLayout page = Ui.page(this);
        page.addView(Ui.crumb(this, "电子纸阅读系统 · 返回键=上一级"));
        page.addView(Ui.pageTitle(this, "JDRead OS"));

        final Button cont = Ui.button(this, continueText());
        cont.setTextSize(22);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 96));
        clp.topMargin = Ui.dp(this, 6);
        clp.bottomMargin = Ui.dp(this, 6);
        page.addView(cont, clp);
        cont.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (clickTooFast()) {
                    return;
                }
                Book b = mostRecentBook();
                if (b == null) {
                    toast("书库为空：先用「网络传书」传书进来");
                    return;
                }
                openBook(b);
            }
        });

        LinearLayout row1 = Ui.vbox(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout row2 = Ui.vbox(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        Button bLib = homeButton("书库", P_LIBRARY);
        Button bShare = homeButton("网络传书", P_TRANSFER);
        Button bFiles = homeButton("文件", P_FILES);
        Button bSet = homeButton("设置", P_SETTINGS);
        row1.addView(bLib, weight());
        row1.addView(bShare, weight());
        row2.addView(bFiles, weight());
        row2.addView(bSet, weight());
        page.addView(row1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        page.addView(row2, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 焦点顺序写死，方向键走位可预期（2×2 网格）
        cont.setId(1001);
        bLib.setId(1002);
        bShare.setId(1003);
        bFiles.setId(1004);
        bSet.setId(1005);
        cont.setNextFocusDownId(1002);
        bLib.setNextFocusUpId(1001);
        bLib.setNextFocusRightId(1003);
        bLib.setNextFocusDownId(1004);
        bShare.setNextFocusUpId(1001);
        bShare.setNextFocusLeftId(1002);
        bShare.setNextFocusDownId(1005);
        bFiles.setNextFocusUpId(1002);
        bFiles.setNextFocusRightId(1005);
        bSet.setNextFocusUpId(1003);
        bSet.setNextFocusLeftId(1004);

        final TextView status = Ui.hint(this, homeStatus());
        page.addView(status, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return new Page() {
            public String title() {
                return "首页";
            }
            public View view() {
                return page;
            }
            public void onShow() {
                cont.setText(continueText());
                status.setText(homeStatus());
                cont.requestFocus();      // 回到首页永远从「继续阅读」开始，走位可预期
            }
            public boolean onKey(int keyCode, KeyEvent event) {
                // WASD 全替代（A 键被 keylayout 误映射成 CTRL_LEFT）：方向全部自己挪焦点，
                // 不依赖框架的 DPAD 焦点导航 —— 宫格里 W=上 S=下 A=左 D=右
                int action = KeyRouter.actionOf(keyCode);
                int dir = -1;
                if (action == KeyRouter.UP) {
                    dir = View.FOCUS_UP;
                } else if (action == KeyRouter.DOWN) {
                    dir = View.FOCUS_DOWN;
                } else if (action == KeyRouter.LEFT) {
                    dir = View.FOCUS_LEFT;
                } else if (action == KeyRouter.RIGHT) {
                    dir = View.FOCUS_RIGHT;
                } else {
                    return false;
                }
                View f = getCurrentFocus();
                if (f != null) {
                    View n = f.focusSearch(dir);
                    if (n != null && n != f) {
                        n.requestFocus();
                    }
                }
                return true;
            }
            public boolean onKeyUp(int keyCode, KeyEvent event) {
                return false;
            }
        };
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp.setMargins(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
        return lp;
    }

    private Button homeButton(String text, final String pageId) {
        Button b = Ui.button(this, text);
        b.setTextSize(20);
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (clickTooFast()) {
                    return;
                }
                open(pageId);
            }
        });
        return b;
    }

    private String continueText() {
        Book b = mostRecentBook();
        if (b == null) {
            return "继续阅读\n（书库为空）";
        }
        BookState s = BookState.get(b.path);
        String pct = s.finished ? "已读完" : (s.percent > 0 ? (s.percent + "%") : "未开始");
        return "继续阅读\n" + Ui.ellipsize(titleOf(b), 20) + "   " + pct;
    }

    private String homeStatus() {
        String ssid = wifiSsid();
        String wifi = ssid.length() > 0 ? ("WiFi " + Ui.ellipsize(ssid, 18)) : ("WiFi " + wifiShort());
        return "助手 " + (RootCmd.available() ? "就绪" : "未就绪")
                + " · 书库 " + books.size() + " 本"
                + " · 电量 " + batteryLevel() + "%"
                + " · " + wifi;
    }

    // ================= 书库 =================

    private RowAdapter libAdapter;
    private Ui.KeyListView libList;
    private int libKeepRow = 0;           // P75v5：书库最近点选的行（详情关闭后恢复焦点用）

    private Page buildLibrary() {
        final LinearLayout page = Ui.page(this);
        page.addView(Ui.crumb(this, "< 首页"));
        page.addView(Ui.pageTitle(this, "书库"));

        libAdapter = new RowAdapter(this);
        libList = new Ui.KeyListView(this);
        libList.setBackgroundColor(Color.WHITE);
        libList.setDivider(null);
        libList.setDividerHeight(Ui.dp(this, Ui.ROW_GAP));
        libList.setAdapter(libAdapter);
        libList.setFocusableInTouchMode(true);
        libList.setClick(new Ui.KeyListView.Click() {
            public void onPick(int position) {
                libKeepRow = position;            // P75v5：详情关闭后回到被点的行（触摸模式选中态会丢）
                if (position == 0) {
                    back();       // 5 键操作：首行「← 返回首页」
                    return;
                }
                int idx = position - 1;
                if (idx >= 0 && idx < books.size()) {
                    showDetail(books.get(idx));
                }
            }

            public void onHold(int position) {
                onPick(position);
            }
        });
        page.addView(libList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final TextView hint = Ui.hint(this, "");
        page.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return new Page() {
            public String title() {
                return "书库";
            }
            public View view() {
                return page;
            }
            public void onShow() {
                refreshBooks();
                List<RowAdapter.Item> rows = new ArrayList<RowAdapter.Item>();
                rows.add(RowAdapter.Item.of("← 返回首页", "确定键"));
                for (int i = 0; i < books.size(); i++) {
                    Book b = books.get(i);
                    RowAdapter.Item it = new RowAdapter.Item();
                    it.book = true;
                    it.title = Ui.ellipsize(titleOf(b), 16);
                    it.author = Ui.ellipsize(authorOf(b), 12);
                    it.progress = progressOf(b);
                    rows.add(it);
                }
                libAdapter.setItems(rows);
                libList.setFocusableInTouchMode(true);
                // P75v5：触摸模式下框架选中态会丢（详情弹层关闭后尤其如此），
                // 恢复到「最近点选的行」而不是强制回首行；越界（书籍增删后）回首行
                if (libKeepRow < 0 || libKeepRow > rows.size() - 1) {
                    libKeepRow = 0;
                }
                if (libList.getSelectedItemPosition() < 0) {
                    libList.setSelection(libKeepRow);
                }
                libList.requestFocus();
                libList.requestFocusFromTouch();
                hint.setText(books.isEmpty()
                        ? "书库为空 · 用「网络传书」把 txt/epub 传进来"
                        : "共 " + books.size() + " 本 · 方向键选择 · 确定键看详情 · 首行「← 返回首页」");
            }
            public boolean onKey(int keyCode, KeyEvent event) {
                return false;
            }
            public boolean onKeyUp(int keyCode, KeyEvent event) {
                return false;
            }
        };
    }

    private String titleOf(Book b) {
        if (b.title != null && b.title.length() > 0) {
            return b.title;
        }
        String n = b.fileName();
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    private String authorOf(Book b) {
        if (b.author != null && b.author.length() > 0) {
            return Ui.ellipsize(b.author, 10);
        }
        try {
            String[] meta = MetaCache.get(b.path);
            if (meta != null && meta.length > 1 && meta[1] != null && meta[1].length() > 0) {
                return Ui.ellipsize(meta[1], 10);
            }
        } catch (Throwable t) {
            // ignore
        }
        return "未知作者";
    }

    private String progressOf(Book b) {
        BookState s = BookState.get(b.path);
        if (s.finished) {
            return "已读完";
        }
        if (s.percent > 0) {
            return s.percent + "%";
        }
        int p = legacyPercent(b.path);
        return p > 0 ? (p + "%") : "未读";
    }

    private int legacyPercent(String path) {
        // P4：老 reading.txt 的进度在首次迁移时已并进 library.json，这里直接读统一存储
        return BookState.get(path).percent;
    }

    private Book mostRecentBook() {
        List<BookState> states = BookState.all();
        for (int i = 0; i < states.size(); i++) {
            String p = states.get(i).path;
            for (int k = 0; k < books.size(); k++) {
                if (p.equals(books.get(k).path)) {
                    return books.get(k);
                }
            }
        }
        return books.isEmpty() ? null : books.get(0);
    }

    // ================= 书籍详情（原地弹层，不跳新页面） =================

    private void showDetail(Book b) {
        detailBook = b;
        detailFocus = 0;
        overlayLayer.removeAllViews();

        LinearLayout panel = Ui.vbox(this);
        panel.setBackgroundResource(R.drawable.panel_bg);
        panel.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 12));

        TextView name = Ui.tv(this, titleOf(b), Ui.S_TITLE, true);
        name.setSingleLine(false);
        panel.addView(name, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(Ui.line(this));

        BookState s = BookState.get(b.path);
        addDetailRow(panel, "作者", authorOf(b));
        if (b.path.toLowerCase().endsWith(".cbz")) {
            addDetailRow(panel, "类型", "画册（按页翻看）");   // CBZ 没有“字数”，拿文件字节估字数会显示成“50 万字”
        } else {
            addDetailRow(panel, "字数", BookState.fmtChars(s.chars > 0 ? s.chars
                    : BookState.estimateChars(b.path)));
        }
        addDetailRow(panel, "阅读进度", progressOf(b));
        addDetailRow(panel, "首次阅读", BookState.fmtTime(s.firstTs));
        addDetailRow(panel, "最后阅读", BookState.fmtTime(s.lastTs));
        addDetailRow(panel, "文件位置", Ui.ellipsize(b.fileName(), 24));

        detailActionA = Ui.button(this, "继续阅读");
        detailActionB = Ui.button(this, "返回");
        for (int i = 0; i < 2; i++) {
            final Button btn = (i == 0) ? detailActionA : detailActionB;
            final int idx = i;
            btn.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (idx == 0) {
                        // 先把书抓住：closeDetail() 会把 detailBook 置空，否则 openBook 收到的是 null
                        final Book opened = detailBook;
                        closeDetail();
                        openBook(opened);
                    } else {
                        closeDetail();
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56));
            lp.topMargin = Ui.dp(this, i == 0 ? 12 : 6);
            panel.addView(btn, lp);
        }

        TextView hint = Ui.hint(this, "上下键选择按钮 · 确定键执行 · 返回键关闭");
        panel.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout wrap = Ui.vbox(this);
        wrap.addView(panel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.gravity = Gravity.CENTER_VERTICAL;
        wlp.leftMargin = Ui.dp(this, 24);
        wlp.rightMargin = Ui.dp(this, 24);
        overlayLayer.setBackgroundColor(Color.WHITE);
        overlayLayer.addView(wrap, wlp);
        detailActionA.requestFocus();
    }

    private void addDetailRow(LinearLayout panel, String title, String value) {
        LinearLayout r = Ui.row(this, title, value);
        r.setFocusable(false);
        r.setBackgroundResource(R.drawable.row_normal);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        lp.topMargin = Ui.dp(this, 2);
        panel.addView(r, lp);
    }

    private void closeDetail() {
        overlayLayer.removeAllViews();
        // 关键：showDetail 给整个 overlayLayer 铺了白底，关详情必须清掉，
        // 否则一层全屏白幕留在内容层上方 —— 这就是「详情返回白屏」的元凶
        overlayLayer.setBackgroundColor(Color.TRANSPARENT);
        detailBook = null;
        if (current != null) {
            current.onShow();
        }
    }

    private boolean onDetailKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            closeDetail();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            detailFocus = 1 - detailFocus;
            (detailFocus == 0 ? detailActionA : detailActionB).requestFocus();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            (detailFocus == 0 ? detailActionA : detailActionB).performClick();
            return true;
        }
        return true;
    }

    // ================= 网络传书 =================

    private Page buildTransfer() {
        final LinearLayout page = Ui.page(this);
        page.addView(Ui.crumb(this, "< 上一级"));
        page.addView(Ui.pageTitle(this, "网络传书"));

        final LinearLayout info = Ui.vbox(this);
        page.addView(info, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final ImageView qr = new ImageView(this);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                Ui.dp(this, 200), Ui.dp(this, 200));
        qlp.gravity = Gravity.CENTER_HORIZONTAL;
        qlp.topMargin = Ui.dp(this, 6);
        page.addView(qr, qlp);

        final LinearLayout fileBox = Ui.vbox(this);
        final ListView list = new ListView(this);
        final RowAdapter adapter = new RowAdapter(this);
        list.setBackgroundColor(Color.WHITE);
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(this, Ui.ROW_GAP));
        list.setAdapter(adapter);
        list.setFocusable(false);              // 只做展示：焦点留给「开启/关闭传输服务」按钮
        list.setFocusableInTouchMode(false);

        final Button toggle = Ui.button(this, "开启传输服务");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 64));
        tlp.topMargin = Ui.dp(this, 6);
        page.addView(toggle, tlp);

        // 5 键操作：本页没有列表焦点，给一个能上下走到的「返回首页」按钮
        final Button backBtn = Ui.button(this, "← 返回首页");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56));
        blp.topMargin = Ui.dp(this, 6);
        page.addView(backBtn, blp);
        backBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                back();
            }
        });

        page.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final TextView hint = Ui.hint(this, "");
        page.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable refresh = new Runnable() {
            public void run() {
                boolean on = share != null && share.isRunning();
                info.removeAllViews();
                info.addView(detailRow("状态", on ? "运行中" : "未开启"));
                if (on) {
                    String url = "http://" + ipText() + ":" + share.getPort();
                    info.addView(detailRow("地址", url));
                    info.addView(detailRow("存放位置", "/sdcard/Books"));
                    android.graphics.Bitmap bmp = QrUtil.encode(url, 380);
                    if (bmp != null) {
                        qr.setImageBitmap(bmp);
                        qr.setVisibility(View.VISIBLE);
                    } else {
                        qr.setVisibility(View.GONE);
                    }
                } else {
                    qr.setVisibility(View.GONE);
                    info.addView(detailRow("提示", "需先连接 WiFi"));
                }
                List<RowAdapter.Item> rows = new ArrayList<RowAdapter.Item>();
                File dir = new File(Environment.getExternalStorageDirectory(), "Books");
                File[] fs = dir.listFiles();
                if (fs != null) {
                    Arrays.sort(fs);
                    for (int i = 0; i < fs.length; i++) {
                        if (fs[i].isFile()) {
                            rows.add(RowAdapter.Item.of(Ui.ellipsize(fs[i].getName(), 30),
                                    (fs[i].length() / 1024) + " KB"));
                        }
                    }
                }
                adapter.setItems(rows);
                hint.setText(on ? "手机扫码或浏览器打开地址上传 · 下键到「← 返回首页」"
                        : "确定键开启服务 · 下键到「← 返回首页」");
            }
        };

        final Button toggleRef = toggle;
        toggle.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (share.isRunning()) {
                    share.stop();
                    toast("传输服务已关闭");
                } else {
                    try {
                        share.start();
                        toast("传输服务已开启：" + ipText() + ":" + share.getPort());
                    } catch (Exception e) {
                        toast("开启失败：" + e.getMessage());
                    }
                }
                toggleRef.setText(share.isRunning() ? "关闭传输服务" : "开启传输服务");
                refresh.run();
            }
        });

        return new Page() {
            public String title() {
                return "网络传书";
            }
            public View view() {
                return page;
            }
            public void onShow() {
                boolean on = share != null && share.isRunning();
                toggle.setText(on ? "关闭传输服务" : "开启传输服务");
                refresh.run();
                toggle.requestFocus();
            }
            public boolean onKey(int keyCode, KeyEvent event) {
                return false;
            }
            public boolean onKeyUp(int keyCode, KeyEvent event) {
                return false;
            }
        };
    }

    private LinearLayout detailRow(String title, String value) {
        LinearLayout r = Ui.row(this, title, value);
        r.setFocusable(false);
        r.setBackgroundResource(R.drawable.row_normal);
        return r;
    }

    // ================= 文件 =================

    private Page buildFiles(final File dir) {
        currentDir = dir == null ? new File(ROOT_DIR) : dir;
        final LinearLayout page = Ui.page(this);
        page.addView(Ui.crumb(this, ROOT_DIR.equals(currentDir.getAbsolutePath())
                ? "< 首页" : "< 上一级"));
        page.addView(Ui.pageTitle(this, "文件 · " + Ui.ellipsize(currentDir.getName(), 26)));

        final RowAdapter adapter = new RowAdapter(this);
        final Ui.KeyListView list = new Ui.KeyListView(this);
        list.setBackgroundColor(Color.WHITE);
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(this, Ui.ROW_GAP));
        list.setAdapter(adapter);
        list.setFocusableInTouchMode(true);

        final List<File> entries = new ArrayList<File>();
        File[] fs = currentDir.listFiles();
        List<RowAdapter.Item> rows = new ArrayList<RowAdapter.Item>();
        rows.add(RowAdapter.Item.of("← 返回上一级", "确定键"));      // 5 键操作
        if (fs != null) {
            Arrays.sort(fs);
            for (int i = 0; i < fs.length; i++) {
                if (fs[i].getName().startsWith(".")) {
                    continue;
                }
                entries.add(fs[i]);
                if (fs[i].isDirectory()) {
                    rows.add(RowAdapter.Item.of("[ " + Ui.ellipsize(fs[i].getName(), 26) + " ]", "目录"));
                } else {
                    rows.add(RowAdapter.Item.of(Ui.ellipsize(fs[i].getName(), 26),
                            (fs[i].length() / 1024) + " KB"));
                }
            }
        }
        adapter.setItems(rows);
        list.setClick(new Ui.KeyListView.Click() {
            public void onPick(int position) {
                if (position == 0) {
                    back();
                    return;
                }
                int idx = position - 1;
                if (idx < 0 || idx >= entries.size()) {
                    return;
                }
                File f = entries.get(idx);
                if (f.isDirectory()) {
                    openPage(newFilePage(f));
                    return;
                }
                String n = f.getName().toLowerCase();
                if (n.endsWith(".txt") || n.endsWith(".epub") || n.endsWith(".cbz")) {
                    // P7：这三种（含 EPUB / CBZ）都由自研阅读器打开
                    openInReader(f.getAbsolutePath());
                    return;
                }
                if (n.endsWith(".pdf") || n.endsWith(".mobi") || n.endsWith(".azw3")
                        || n.endsWith(".chm") || n.endsWith(".azw") || n.endsWith(".fb2")) {
                    unsupported(f.getName());     // P7：不再交给京东阅读
                    return;
                }
                toast("这个类型暂时打不开：" + f.getName());
            }

            public void onHold(int position) {
                onPick(position);
            }
        });

        page.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        page.addView(Ui.hint(this, currentDir.getAbsolutePath() + " · 确定键进入 · 首行「← 返回上一级」"),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return new Page() {
            public String title() {
                return "文件";
            }
            public View view() {
                return page;
            }
            public void onShow() {
                list.setFocusableInTouchMode(true);
                list.setSelection(0);      // 首行 = 「← 返回上一级」，先露出来
                list.requestFocus();
                list.requestFocusFromTouch();
            }
            public boolean onKey(int keyCode, KeyEvent event) {
                return false;
            }
            public boolean onKeyUp(int keyCode, KeyEvent event) {
                return false;
            }
        };
    }

    /** 文件页里进目录：直接压一个新的文件页（返回键就回到上一层目录） */
    private void openPage(Page p) {
        pushPage(p);
    }

    private Page newFilePage(File f) {
        return buildFiles(f);
    }

    // ================= 设置中心 =================

    private Page buildSettingsHub() {
        return new ListPage(this, "首页 › 设置", "设置", "方向键选择 · 确定键进入 · 返回键回上一页",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        switch (position) {
                            case 0: open(P_NET); break;
                            case 1: open(P_DISPLAY); break;
                            case 2: open(P_READING); break;
                            case 3: open(P_SYSTEM); break;
                            default: break;
                        }
                    }
                })
                .add("网络", wifiShort())
                .add("显示", "前光 " + lightPercent() + "%")
                .add("阅读", "字号 " + readFontSize() + " px · " + ReaderConfig.typefaceName(typefaceOf()))
                .add("系统", "电量 " + batteryLevel() + "% · v" + versionName());
    }

    /** 显示：前光 / 刷新模式 / 睡眠屏 */
    /** 显示：前光 / 刷新模式 */
    private Page buildDisplayHub() {
        return new ListPage(this, "设置 › 显示", "显示", "方向键选择 · 确定键进入 · 返回键回设置",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        switch (position) {
                            case 0: open(P_LIGHT); break;
                            case 1: open(P_REFRESH); break;
                            case 2: open(P_POSTERS); break;
                            default: break;
                        }
                    }
                })
                .add("前光", ScreenLight.percent() + "%")
                .add("刷新模式", "每 " + Config.getInt(Config.KEY_REFRESH_EVERY, 15) + " 页")
                .add("休眠海报", posterSummary());
    }

    /** 阅读：字体 / 排版 / 翻页 / 目录 */
    private Page buildReadingHub() {
        return new ListPage(this, "设置 › 阅读", "阅读", "方向键选择 · 确定键进入 · 返回键回设置",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        switch (position) {
                            case 0: open(P_FONT); break;
                            case 1: open(P_LAYOUT); break;
                            case 2: open(P_PAGETURN); break;
                            case 3: open(P_TOCCFG); break;
                            default: break;
                        }
                    }
                })
                .add("字体", readFontSize() + " px · " + ReaderConfig.typefaceName(typefaceOf()))
                .add("排版", "行距 " + fmt2(readerConfig().lineSpacing) + " · 边距 "
                        + readerConfig().marginX + "% · 段间距 " + fmt2(readerConfig().paraSpace) + " 字")
                .add("翻页", "每 " + Config.getInt(Config.KEY_REFRESH_EVERY, 15) + " 页全刷")
                .add("目录", ReaderConfig.tocLevelName(readerConfig().tocLevel));
    }

    private int typefaceOf() {
        return readerConfig().typeface;
    }

    private ReaderConfig readerConfig() {
        ReaderConfig rc = ReaderConfig.load(null);
        if (!rc.loaded) {
            rc.fontSize = ReaderConfig.fontForTier(Config.getInt(Config.KEY_FONT_SIZE, 2));
            rc.refreshEvery = Config.getInt(Config.KEY_REFRESH_EVERY, ReaderConfig.DEF_REFRESH);
        }
        return rc;
    }

    private static String fmt2(float v) {
        return String.format(java.util.Locale.US, "%.2f", v);
    }

    /** 字体：字号 + 字体（默认就是宋体，长文阅读更像专业阅读器） */
    private Page buildFontPage() {
        return new ListPage(this, "设置 › 阅读 › 字体", "字体", "左右调值 · 确定键下一档 · 返回键回上一级",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        ReaderConfig rc = readerConfig();
                        // P6：步长/夹取/取模只有 ReaderConfig.adjust 一份
                        ReaderConfig.adjust(rc, position == 0 ? ReaderConfig.K_FONT : ReaderConfig.K_TYPEFACE, dir);
                        ReaderConfig.save(rc, null);
                        refreshFontPage(page);
                    }
                })
                .add("字号", readFontSize() + " px")
                .add("字体", ReaderConfig.typefaceName(typefaceOf()))
                .add("字体说明", "内置方正新书宋等 4 种，见下方提示");
    }

    private void refreshFontPage(ListPage page) {
        ReaderConfig rc = readerConfig();
        page.clear();
        page.add("字号", rc.fontSize + " px");
        page.add("字体", ReaderConfig.typefaceName(rc.typeface));
        page.add("字体说明", "方正新书宋等 4 种");
        page.apply();
    }

    /** P55：当前高光样式名（hl_style 1..5） */
    private String hlStyleName() {
        int v = Math.max(1, Math.min(3, AppSettings.getInt("hl_style", 1)));
        return new String[] { "", "浅灰带", "深灰带", "下划线", "双下划线", "波浪线" }[v];
    }

    private String posterSummary() {
        int n = Posters.list().size();
        return n == 0 ? "未设置（上传 1072×1448 图）" : (n + " 张已就绪");
    }

    /** P59：休眠海报（重做）——随机/固定双模式 + 全屏大图浏览选择器；修 P57 的 position 错位 */
    private Page buildPostersPage() {
        return new ListPage(this, "设置 › 显示 › 休眠海报", "休眠海报（息屏画面）",
                "左右切换 · 确定键执行 · 返回键回上一级",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        if (position == 0 && dir != 0) {
                            // 模式切换
                            String m = AppSettings.get("poster_mode", "random");
                            String nm = "random".equals(m) ? "fixed" : "random";
                            AppSettings.put("poster_mode", nm);
                            toast("模式：" + ("random".equals(nm) ? "随机轮换" : "固定一张"));
                        } else if (position == 1) {
                            // 全屏大图浏览并固定
                            try {
                                startActivity(new android.content.Intent(HomeActivity.this,
                                        PosterGridActivity.class));
                            } catch (Throwable t) {
                                toast("打不开：" + t);
                            }
                        } else if (position == 2) {
                            toast("正在应用海报…");
                            String r = Posters.apply(AppSettings.get("poster_mode", "random"),
                                    AppSettings.get("poster_fixed", ""));
                            toast(r.replace("\n", " ｜ "));
                        } else if (position == 3) {
                            toast(Posters.restoreFactory());
                        }
                        refreshPosters(page);
                    }
                })
                .add("模式", posterModeText())
                .add("浏览海报并固定", Posters.list().size() + " 张（网格 4/页，最多 8）")
                .add("立即应用", "确定键执行（自动灰度 + Floyd-Steinberg 抖动）")
                .add("恢复系统默认", "确定键执行（清除 standby-1..3）");
    }

    private String posterModeText() {
        String m = AppSettings.get("poster_mode", "random");
        String fixed = AppSettings.get("poster_fixed", "");
        if ("fixed".equals(m)) {
            return "固定一张：" + (fixed.length() > 0 ? fixed : "（未选，先去浏览海报）");
        }
        return "随机轮换（最多 3 张）";
    }

    private void refreshPosters(ListPage page) {
        page.clear();
        page.add("模式", posterModeText());
        page.add("浏览海报并固定", Posters.list().size() + " 张（网格 4/页，最多 8）");
        page.add("立即应用", "确定键执行（自动灰度 + Floyd-Steinberg 抖动）");
        page.add("恢复系统默认", "确定键执行（清除 standby-1..3）");
        page.apply();
    }

    /** 排版：行距 / 字距 / 页边距 / 对比度 / 平滑 / 高光样式 */
    private Page buildLayoutPage() {
        return new ListPage(this, "设置 › 阅读 › 排版", "排版", "左右调值 · 确定键下一档 · 返回键回上一级",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        ReaderConfig rc = readerConfig();
                        // P6：行距/字距/边距/段间距/缩进/对比度/平滑 都走 ReaderConfig.adjust
                        String[] keys = new String[] { ReaderConfig.K_LINE, ReaderConfig.K_LETTER,
                                ReaderConfig.K_MARGIN_X, ReaderConfig.K_MARGIN_Y,
                                ReaderConfig.K_PARA_SPACE, ReaderConfig.K_INDENT,
                                ReaderConfig.K_CONTRAST, ReaderConfig.K_SMOOTH };
                        if (position >= 0 && position < keys.length) {
                            ReaderConfig.adjust(rc, keys[position], dir);
                        } else if (position == keys.length) {
                            // P55：高光样式（浅灰带/深灰带/下划线/双下划线/波浪线）
                            int v = Math.max(1, Math.min(3, AppSettings.getInt("hl_style", 1)));
                            int n = Math.max(1, Math.min(3, v + (dir >= 0 ? 1 : -1)));
                            if (n != v) {
                                AppSettings.putInt("hl_style", n);
                                toast("高光样式：" + new String[] { "", "铅笔线", "荧光笔", "批注" }[n]);
                            }
                        }
                        ReaderConfig.save(rc, null);
                        refreshLayoutPage(page);
                    }
                })
                .add("行间距", fmt2(readerConfig().lineSpacing))
                .add("字间距", Math.round(readerConfig().letterScale * 100) + "%")
                .add("左右边距", readerConfig().marginX + "%（屏宽）")
                .add("上下边距", readerConfig().marginY + "%（屏高）")
                .add("段间距", fmt2(readerConfig().paraSpace) + " 字")
                .add("首行缩进", readerConfig().indent ? "开（2 字）" : "关")
                .add("对比度", ReaderConfig.contrastName(readerConfig().contrast))
                .add("显示平滑", readerConfig().smooth ? "开" : "关（更锐利）")
                .add("高光样式", hlStyleName());
    }

    private void refreshLayoutPage(ListPage page) {
        ReaderConfig rc = readerConfig();
        page.clear();
        page.add("行间距", fmt2(rc.lineSpacing));
        page.add("字间距", Math.round(rc.letterScale * 100) + "%");
        page.add("左右边距", rc.marginX + "%（屏宽）");
        page.add("上下边距", rc.marginY + "%（屏高）");
        page.add("段间距", fmt2(rc.paraSpace) + " 字");
        page.add("首行缩进", rc.indent ? "开（2 字）" : "关");
        page.add("对比度", ReaderConfig.contrastName(rc.contrast));
        page.add("显示平滑", rc.smooth ? "开" : "关（更锐利）");
        page.add("高光样式", hlStyleName());
        page.apply();
    }

    /** 翻页：刷新间隔 + 键位说明 */
    private Page buildPageTurnPage() {
        return new ListPage(this, "设置 › 阅读 › 翻页", "翻页", "左右调值 · 返回键回上一级",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        if (position == 0) {
                            cycleRefresh(dir);
                        }
                        refreshPageTurnPage(page);
                    }
                })
                .add("翻页刷新间隔", Config.getInt(Config.KEY_REFRESH_EVERY, 15) + " 页")
                .add("阅读键位", "A/D 翻页 · W 目录 · S 菜单")
                .add("返回行为", "第一次回目录，第二次回书架");
    }

    private void refreshPageTurnPage(ListPage page) {
        page.clear();
        page.add("翻页刷新间隔", Config.getInt(Config.KEY_REFRESH_EVERY, 15) + " 页");
        page.add("阅读键位", "A/D 翻页 · W 目录 · S 菜单");
        page.add("返回行为", "第一次回目录，第二次回书架");
        page.apply();
    }

    /** 目录：层级显示 + 重建缓存 */
    private Page buildTocConfigPage() {
        return new ListPage(this, "设置 › 阅读 › 目录", "目录", "左右调值 · 确定键执行 · 返回键回上一级",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        if (position == 0) {
                            ReaderConfig rc = readerConfig();
                            rc.tocLevel = (rc.tocLevel + ((dir == 0) ? 1 : dir) + 3) % 3;
                            ReaderConfig.save(rc, null);
                            refreshTocPage(page);
                        } else if (position == 1) {
                            if (confirm("rebuildToc")) {
                                int n = clearCaches(".toc");
                                toast("已重建目录：清掉 " + n + " 个缓存，下次开书自动重扫");
                                refreshTocPage(page);
                            }
                        }
                    }
                })
                .add("目录层级", ReaderConfig.tocLevelName(readerConfig().tocLevel))
                .add("重建目录缓存", countCaches(".toc") + " 个（确定键，需按两次）");
    }

    private void refreshTocPage(ListPage page) {
        page.clear();
        page.add("目录层级", ReaderConfig.tocLevelName(readerConfig().tocLevel));
        page.add("重建目录缓存", countCaches(".toc") + " 个（确定键，需按两次）");
        page.apply();
    }

    /** 系统：电源 / 电池 / 时间 / 存储 / 关于设备 / 高级设置 */
    private Page buildSystemHub() {
        return new ListPage(this, "设置 › 系统", "系统", "方向键选择 · 确定键进入 · 返回键回设置",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        switch (position) {
                            case 0: open(P_POWER); break;
                            case 1: open(P_BATTERY); break;
                            case 2: open(P_TIME); break;
                            case 3: open(P_STORAGE); break;
                            case 4: open(P_ABOUT); break;
                            case 5: open(P_ADVANCED); break;
                            default: break;
                        }
                    }
                })
                .add("电源", "自动关机 " + powerOffName(powerOffMinutes()))
                .add("电池", "电量 " + batteryLevel() + "%")
                .add("时间", nowText("HH:mm"))
                .add("存储", "可用 " + freeMb() + " M")
                .add("关于设备", Build.MODEL)
                .add("高级设置", "传输服务 · 清空记录");
    }

    /** 电源：自动关机 / 息屏 / 省电建议（电量明细在「电池」页，两页不重复） */
    private Page buildPowerPage() {
        return new ListPage(this, "设置 › 系统 › 电源", "电源", "确定键或左右键切换 · 返回键回上一级",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        if (position == 0) {
                            cyclePowerOff();
                        } else if (position == 1) {
                            cycleSleepTimeout();
                        }
                        refreshPowerPage(page);
                    }
                })
                .add("自动关机", powerOffName(powerOffMinutes()))
                .add("息屏时间", sleepName(screenTimeout()))
                .add("省电建议", "不用时自动息屏 + 自动关机");
    }

    private void refreshPowerPage(ListPage page) {
        page.clear();
        page.add("自动关机", powerOffName(powerOffMinutes()));
        page.add("息屏时间", sleepName(screenTimeout()));
        page.add("省电建议", "不用时自动息屏 + 自动关机");
        page.apply();
    }

    /** 刷新模式：翻页间隔 / 一键全屏刷新 / 系统自动全刷 / 自动重绘 / 提示停留 / 说明 */
    private Page buildRefreshPage() {
        return new ListPage(this, "设置 › 显示 › 刷新模式", "刷新模式",
                "左右调值 · 确定键执行 · 返回键回上一级",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        if (position == 0) {
                            cycleRefresh(dir);
                        } else if (position == 1) {
                            fullRefreshOnce();
                        } else if (position == 2) {
                            cycleAutoRefresh(dir);
                        } else if (position == 3) {
                            toggleAutoRepaint();
                        } else if (position == 4) {
                            cycleToast(dir);
                        }
                        refreshRefreshPage(page);
                    }
                })
                .add("翻页刷新间隔", Config.getInt(Config.KEY_REFRESH_EVERY, 15) + " 页")
                .add("一键全屏刷新", "确定键执行（整屏重绘）")
                .add("系统自动全刷", autoRefreshTimes() + " 次（0 = 关闭）")
                .add("自动重绘", autoRepaintOn() ? "开（每 " + Config.getInt(Config.KEY_REFRESH_EVERY, 15) + " 页）" : "关")
                .add("提示停留时长", toastMs() + " 毫秒")
                .add("说明", "硬件全刷与动画已停用（曾导致显示异常）");
    }

    private void refreshRefreshPage(ListPage page) {
        page.clear();
        page.add("翻页刷新间隔", Config.getInt(Config.KEY_REFRESH_EVERY, 15) + " 页");
        page.add("一键全屏刷新", "确定键执行（整屏重绘）");
        page.add("系统自动全刷", autoRefreshTimes() + " 次（0 = 关闭）");
        page.add("自动重绘", autoRepaintOn() ? "开（每 " + Config.getInt(Config.KEY_REFRESH_EVERY, 15) + " 页）" : "关");
        page.add("提示停留时长", toastMs() + " 毫秒");
        page.add("说明", "硬件全刷与动画已停用（曾导致显示异常）");
        page.apply();
    }

    private boolean autoRepaintOn() {
        return AppSettings.getBool("auto_repaint", false);
    }

    private void toggleAutoRepaint() {
        boolean next = !autoRepaintOn();
        AppSettings.putBool("auto_repaint", next);
        toast("自动重绘：" + (next ? "每 " + Config.getInt(Config.KEY_REFRESH_EVERY, 15) + " 页整屏刷一次"
                : "已关闭"));
    }

    private Page buildNetHub() {
        return new ListPage(this, "设置 › 网络", "网络", "方向键选择 · 确定键进入 · 返回键回设置",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        if (position == 0) {
                            open(P_WIFI);
                        } else if (position == 1) {
                            open(P_BLUETOOTH);
                        } else if (position == 2) {
                            open(P_TRANSFER);
                        }
                    }
                })
                .add("WiFi", wifiShort())
                .add("蓝牙", bluetoothShort())
                .add("网络传书", (share != null && share.isRunning()) ? "运行中" : "未开启");
    }

    /** 蓝牙状态（一行字，右侧状态列显示用） */
    private String bluetoothShort() {
        try {
            android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (a == null) {
                return "无模块";
            }
            if (!a.isEnabled()) {
                return "已关闭";
            }
            int n = 0;
            try {
                java.util.Set<android.bluetooth.BluetoothDevice> set = a.getBondedDevices();
                n = set == null ? 0 : set.size();
            } catch (Throwable t) {
                n = 0;
            }
            return n > 0 ? ("已配对 " + n) : "已开启";
        } catch (Throwable t) {
            return "未知";
        }
    }





    private Page buildBattery() {
        // P6：电量读取统一走 Battery（以前这里、首页状态栏、睡眠屏各写一份）
        Intent bat = Battery.raw(this);
        int volt = (bat == null) ? 0 : bat.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
        int temp = (bat == null) ? 0 : bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        String tech = (bat == null) ? "未知"
                : String.valueOf(bat.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY));

        return new ListPage(this, "设置 › 系统 › 电池", "电池", "返回键回系统设置", null)
                .add("电量", Battery.level(this) + "%")
                .add("状态", Battery.statusText(bat))
                .add("电压", volt + " mV")
                .add("温度", (temp / 10.0) + " ℃")
                .add("健康", Battery.healthText(bat))
                .add("材料", tech);
    }

    private static final int[] POWEROFF_CHOICES = new int[] { 0, 15, 30, 60, 120 };
    private static final String[] POWEROFF_NAMES = new String[] {
            "永不", "15 分钟", "30 分钟", "1 小时", "2 小时" };
    private static final int[] TOAST_CHOICES = new int[] { 800, 1200, 1800, 2500, 3500, 5000 };

    private static String powerOffName(int minutes) {
        for (int i = 0; i < POWEROFF_CHOICES.length; i++) {
            if (POWEROFF_CHOICES[i] == minutes) {
                return POWEROFF_NAMES[i];
            }
        }
        return minutes + " 分钟";
    }

    private void cyclePowerOff() {
        int next = Cycle.next(POWEROFF_CHOICES, powerOffMinutes(), 1);
        try {
            Settings.System.putInt(getContentResolver(), "auto_poweroff_timeout", next);
            toast("自动关机：" + POWEROFF_NAMES[Cycle.indexOf(POWEROFF_CHOICES, next)]);
        } catch (Throwable t) {
            toast("设置失败：" + t.getMessage());
        }
    }

    /** P34 保留：系统级息屏超时（Settings.System.SCREEN_OFF_TIMEOUT）——用户挺喜欢，不在删除范围 */
    private void cycleSleepTimeout() {
        int next = Cycle.next(SLEEP_CHOICES, screenTimeout(), 1);
        try {
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, next);
            toast("息屏时间：" + SLEEP_NAMES[Cycle.indexOf(SLEEP_CHOICES, next)]);
        } catch (Throwable t) {
            toast("设置失败：" + t.getMessage());
        }
    }

    /** P34 保留：充电时保持常亮（系统设置 STAY_ON_WHILE_PLUGGED_IN） */
    private void toggleStayOn() {
        int next = stayOnWhilePlugged() ? 0 : 7;
        try {
            Settings.System.putInt(getContentResolver(),
                    Settings.System.STAY_ON_WHILE_PLUGGED_IN, next);
            toast("充电时保持常亮：" + (next == 0 ? "已关闭" : "已开启"));
        } catch (Throwable t) {
            toast("设置失败：" + t.getMessage());
        }
    }

    private int powerOffMinutes() {
        try {
            return Settings.System.getInt(getContentResolver(), "auto_poweroff_timeout", 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    private Page buildTime() {
        long up = SystemClock.elapsedRealtime();
        return new ListPage(this, "设置 › 系统 › 时间", "时间", "返回键回系统设置（重新进入即刷新）", null)
                .add("当前时间", nowText("HH:mm:ss"))
                .add("日期", nowText("yyyy-MM-dd EEEE"))
                .add("时区", java.util.TimeZone.getDefault().getDisplayName(false, java.util.TimeZone.SHORT))
                .add("24 小时制", is24Hour() ? "已开启" : "已关闭")
                .add("自动时间", autoTime() ? "已开启（网络自动）" : "已关闭")
                .add("开机时长", (up / 3600000) + " 小时 " + ((up / 60000) % 60) + " 分钟")
                .add("说明", "本机无内置电池时钟校准，联网后可自动校时");
    }

    private Page buildAbout() {
        String kernel = System.getProperty("os.version", "?");
        String serial = readProp("ro.serialno");
        String cpu = readProp("ro.board.platform");
        long[] mem = memoryMb();
        return new ListPage(this, "设置 › 系统 › 关于设备", "关于设备", "返回键回系统设置", null)
                .add("设备型号", Build.MODEL)
                .add("系统", "Android " + Build.VERSION.RELEASE + " · API " + Build.VERSION.SDK_INT)
                .add("桌面版本", "JDRead OS v" + versionName())
                .add("硬件", cpu + " · 内核 " + kernel)
                .add("屏幕", screenSize() + " · 触摸" + (touchDisabled() ? "已禁用" : "可用"))
                .add("内存", mem[0] + " / " + mem[1] + " MB")
                .add("存储", "可用 " + freeMb() + " MB");
    }

    private Page buildStorage() {
        long[] sdcard = space();
        File books = new File(Environment.getExternalStorageDirectory(), "Books");
        long[] bookSpace = dirSpace(books);
        return new ListPage(this, "设置 › 系统 › 存储", "存储", "确定键执行 · 返回键回系统设置",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        if (position == 3) {
                            if (confirm("clearToc")) {
                                int n = clearCaches(".toc");
                                toast("已清理目录缓存 " + n + " 个");
                                refreshStorage(page);
                            }
                        } else if (position == 4) {
                            if (confirm("clearMeta")) {
                                Library.clearMeta();
                                toast("已清理书籍元数据缓存");
                                refreshStorage(page);
                            }
                        } else if (position == 5) {
                            if (confirm("clearRecords")) {
                                Library.clear();
                                AppSettings.reset();
                                toast("已清空阅读记录与设置");
                                refreshStorage(page);
                            }
                        }
                    }
                })
                .add("内部存储", "共 " + sdcard[0] + " M")
                .add("已用 / 可用", sdcard[1] + " M / " + sdcard[2] + " M")
                .add("书库占用", bookSpace[0] + " M · " + countFiles(books, null) + " 个文件")
                .add("清理目录缓存", countCaches(".toc") + " 个（确定键）")
                .add("清理元数据缓存", "确定键")
                .add("清空阅读记录", "再按一次确认");
    }

    private void refreshStorage(ListPage page) {
        long[] sdcard = space();
        File books = new File(Environment.getExternalStorageDirectory(), "Books");
        long[] bookSpace = dirSpace(books);
        page.clear();
        page.add("内部存储", "共 " + sdcard[0] + " M");
        page.add("已用 / 可用", sdcard[1] + " M / " + sdcard[2] + " M");
        page.add("书库占用", bookSpace[0] + " M · " + countFiles(books, null) + " 个文件");
        page.add("清理目录缓存", countCaches(".toc") + " 个（确定键）");
        page.add("清理元数据缓存", "确定键");
        page.add("清空阅读记录", "再按一次确认");
        page.apply();
    }

    /**
     * 高级设置：只放「不属于刷新模式」的系统级开关。
     * 以前这里把刷新页的 5 行又抄了一遍，两页内容重复；现在各页只维护自己的一整套行。
     */
    private Page buildAdvanced() {
        return new ListPage(this, "设置 › 系统 › 高级设置", "高级设置",
                "确定键执行 · 返回键回系统设置",
                new ListPage.Action() {
                    public void run(ListPage page, int position, int dir) {
                        if (position == 0) {
                            toggleShare();
                        } else if (position == 2) {
                            if (confirm("clearAll")) {
                                Library.clear();
                                toast("已清空阅读记录");
                            }
                        }
                        refreshAdvancedPage(page);
                    }
                })
                .add("传输服务", shareRunningText())
                .add("动画与过渡", "已全部关闭（0.0）")
                .add("清空阅读记录", "再按一次确认");
    }

    private String shareRunningText() {
        return (share != null && share.isRunning()) ? "运行中 · " + ipText() : "未开启";
    }

    private void refreshAdvancedPage(ListPage page) {
        page.clear();
        page.add("传输服务", shareRunningText());
        page.add("动画与过渡", "已全部关闭（0.0）");
        page.add("清空阅读记录", "再按一次确认");
        page.apply();
    }

    private int autoRefreshTimes() {
        try {
            return Settings.System.getInt(getContentResolver(), "auto_refresh_press_times", 5);
        } catch (Throwable t) {
            return 5;
        }
    }

    /**
     * 一键全屏刷新（WP-C）：先试 Onyx EPD 通道（EpdProbe.fullRefresh），成功就不铺黑；
     * 失败退化到 RefreshController 的整屏重绘（铺黑再还原）。不写任何内核节点。
     */
    private void fullRefreshOnce() {
        boolean epd = RefreshController.forceFullRefresh(this);
        toast(epd ? "已整屏全刷（EPD 通道）" : "已整屏重绘（闪一下即完成）");
    }

    /** 循环切换：只改设置并提示，刷新交给调用页自己（避免把别的页面的行灌进当前页） */
    private void cycleAutoRefresh(int dir) {
        int[] choices = new int[] { 0, 3, 5, 8, 10 };
        int next = Cycle.next(choices, autoRefreshTimes(), dir);
        try {
            Settings.System.putInt(getContentResolver(), "auto_refresh_press_times", next);
            toast("按 " + next + " 次自动全刷");
        } catch (Throwable t) {
            toast("设置失败：" + t.getMessage());
        }
    }

    private void cycleRefresh(int dir) {
        int next = Cycle.next(REFRESH_CHOICES, Config.getInt(Config.KEY_REFRESH_EVERY, 15), dir);
        Config.put(Config.KEY_REFRESH_EVERY, String.valueOf(next));
        ReaderConfig rc = ReaderConfig.load(null);
        rc.refreshEvery = next;
        ReaderConfig.save(rc, null);
        toast("翻页刷新间隔：" + next + " 页");
    }

    /** 提示停留时长：写 Config 的 toast_ms，EinkToast.duration() 读它（夹在 800~5000） */
    private void cycleToast(int dir) {
        int next = Cycle.next(TOAST_CHOICES, toastMs(), dir);
        Config.put("toast_ms", String.valueOf(next));
        toast("提示停留：" + next + " 毫秒");
    }

    private int toastMs() {
        return Math.max(800, Math.min(5000, Config.getInt("toast_ms", 1800)));
    }

    private void toggleShare() {
        if (share.isRunning()) {
            share.stop();
            toast("传输服务已关闭");
        } else {
            try {
                share.start();
                toast("传输服务已开启：" + ipText() + ":" + share.getPort());
            } catch (Exception e) {
                toast("开启失败：" + e.getMessage());
            }
        }
    }

    /** 破坏性操作确认：第一次按提示，5 秒内再按一次才真的执行（不用系统弹窗） */
    private boolean confirm(String key) {
        long now = System.currentTimeMillis();
        if (key.equals(armedKey) && now - armedAt < 5000) {
            armedKey = "";
            return true;
        }
        armedKey = key;
        armedAt = now;
        toast("再按一次确定键确认（5 秒内）");
        return false;
    }

    private void openBook(Book book) {
        if (book == null || book.path == null) {
            toast("这本书没有本地文件");
            return;
        }
        if (!openInReader(book.path)) {
            // P7：不再把书交给京东阅读（RootCmd.openBook 已停用）；自研阅读器覆盖 TXT/EPUB/CBZ
            unsupported(book.fileName());
        }
    }

    /** 自研阅读器读不了的格式：说清楚，不再偷偷转给别的 App */
    private void unsupported(String fileName) {
        String low = fileName == null ? "" : fileName.toLowerCase();
        String ext = low.lastIndexOf('.') > 0 ? low.substring(low.lastIndexOf('.')) : "";
        toast("暂时打不开 " + ext + " 格式：" + Ui.ellipsize(fileName, 18) + "（支持 TXT / EPUB / CBZ）");
    }

    /**
     * P7：自研阅读器现在能读 TXT / EPUB（CBZ 下一步）；两种都由我们打开，不再交给京东阅读。
     * 其它格式（原书自带 DRM 的 .epub 解析失败时也一样）仍回落到系统助手。
     */
    private boolean openInReader(String path) {
        if (path == null) {
            return false;
        }
        String low = path.toLowerCase();
        if (!low.endsWith(".txt") && !low.endsWith(".epub") && !low.endsWith(".cbz")) {
            return false;
        }
        try {
            Intent i = new Intent(this, TextReaderActivity.class);
            i.putExtra(TextReaderActivity.EXTRA_PATH, path);
            startActivity(i);
            overridePendingTransition(0, 0);
        } catch (Throwable t) {
            toast("打开失败：" + t.getMessage());
        }
        return true;
    }

    private boolean clickTooFast() {
        long now = SystemClock.uptimeMillis();
        if (now - lastClickAt < 500L) {
            return true;
        }
        lastClickAt = now;
        return false;
    }

    private WifiManager wifiManager() {
        return (WifiManager) getSystemService(Context.WIFI_SERVICE);
    }

    private String wifiShort() {
        try {
            WifiManager wm = wifiManager();
            if (wm == null || !wm.isWifiEnabled()) {
                return "已关闭";
            }
            WifiInfo info = wm.getConnectionInfo();
            String ssid = info == null ? null : info.getSSID();
            if (ssid == null) {
                return "未连接";
            }
            if (WifiUtil.cleanSsid(ssid).length() == 0) {
                return "未连接";
            }
            return "已连接";
        } catch (Throwable t) {
            return "未知";
        }
    }

    /** 当前连接的 SSID（WiFi 页与设置里显示用） */
    private String wifiSsid() {
        try {
            WifiManager wm = wifiManager();
            if (wm == null || !wm.isWifiEnabled()) {
                return "";
            }
            WifiInfo info = wm.getConnectionInfo();
            String ssid = info == null ? null : info.getSSID();
            if (ssid == null) {
                return "";
            }
            return WifiUtil.cleanSsid(ssid);
        } catch (Throwable t) {
            return "";
        }
    }

    private String ipText() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> ifs = java.net.NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                java.net.NetworkInterface nif = ifs.nextElement();
                if (nif.isLoopback() || !nif.isUp()) {
                    continue;
                }
                java.util.Enumeration<java.net.InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress a = addrs.nextElement();
                    if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Throwable t) {
            // ignore
        }
        return "0.0.0.0";
    }

    private int batteryLevel() {
        return Battery.level(this);      // P6：统一走 Battery
    }

    /** P5：前光只有 ScreenLight 一个入口（以前这里和 LightPage 各写一份读节点代码） */
    private int lightPercent() {
        return ScreenLight.percent();
    }

    private int readFontSize() {
        ReaderConfig rc = ReaderConfig.load(null);
        if (rc.loaded) {
            return rc.fontSize;
        }
        return ReaderConfig.fontForTier(Config.getInt(Config.KEY_FONT_SIZE, 2));
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "?";
        }
    }

    private int screenTimeout() {
        try {
            return Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 300000);
        } catch (Throwable t) {
            return 300000;
        }
    }

    private boolean stayOnWhilePlugged() {
        try {
            return Settings.System.getInt(getContentResolver(),
                    Settings.System.STAY_ON_WHILE_PLUGGED_IN, 0) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String sleepName(int ms) {
        for (int i = 0; i < SLEEP_CHOICES.length; i++) {
            if (SLEEP_CHOICES[i] == ms) {
                return SLEEP_NAMES[i];
            }
        }
        return (ms / 60000) + " 分钟";
    }

    void toast(String text) {
        EinkToast.show(this, text);      // P5：统一走自研墨水屏通知（原生 Toast 在电纸屏上又小又难看清）
    }

    private String nowText(String pattern) {
        try {
            return new SimpleDateFormat(pattern, Locale.CHINA).format(new java.util.Date());
        } catch (Throwable t) {
            return "—";
        }
    }

    private boolean is24Hour() {
        try {
            return android.text.format.DateFormat.is24HourFormat(this);
        } catch (Throwable t) {
            return true;
        }
    }

    private boolean autoTime() {
        try {
            return Settings.Global.getInt(getContentResolver(), Settings.Global.AUTO_TIME, 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    private String readProp(String key) {
        BufferedReader br = null;
        try {
            Process p = Runtime.getRuntime().exec(new String[] { "getprop", key });
            br = new BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
            String line = br.readLine();
            return (line == null || line.length() == 0) ? "—" : line.trim();
        } catch (Throwable t) {
            return "—";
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

    private String screenSize() {
        try {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            return dm.widthPixels + "×" + dm.heightPixels;
        } catch (Throwable t) {
            return "—";
        }
    }

    private boolean touchDisabled() {
        try {
            return !new File("/dev/input/event1").canRead();
        } catch (Throwable t) {
            return false;
        }
    }

    private long[] memoryMb() {
        long total = 0;
        long avail = 0;
        try {
            BufferedReader br = new BufferedReader(new FileReader("/proc/meminfo"));
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("MemTotal:")) {
                    total = parseKb(line);
                } else if (line.startsWith("MemAvailable:")) {
                    avail = parseKb(line);
                } else if (line.startsWith("MemFree:") && avail == 0) {
                    avail = parseKb(line);
                }
            }
            br.close();
        } catch (Throwable t) {
            // ignore
        }
        return new long[] { total / 1024, avail / 1024 };
    }

    private long parseKb(String line) {
        try {
            String[] p = line.trim().split("\\s+");
            return Long.parseLong(p[1]);
        } catch (Throwable t) {
            return 0;
        }
    }

    private long[] space() {
        try {
            StatFs fs = new StatFs(Environment.getExternalStorageDirectory().getPath());
            long block = fs.getBlockSize();
            long total = (long) fs.getBlockCount() * block / 1024 / 1024;
            long free = (long) fs.getAvailableBlocks() * block / 1024 / 1024;
            return new long[] { total, total - free, free };
        } catch (Throwable t) {
            return new long[] { 0, 0, 0 };
        }
    }

    private long freeMb() {
        return space()[2];
    }

    private long[] dirSpace(File dir) {
        long size = 0;
        File[] fs = dir.listFiles();
        if (fs != null) {
            for (int i = 0; i < fs.length; i++) {
                size += fs[i].isFile() ? fs[i].length() : 0;
            }
        }
        return new long[] { size / 1024 / 1024 };
    }

    private int countFiles(File dir, String suffix) {
        int n = 0;
        File[] fs = dir.listFiles();
        if (fs != null) {
            for (int i = 0; i < fs.length; i++) {
                if (suffix == null) {
                    if (fs[i].isFile()) {
                        n++;
                    }
                } else if (fs[i].getName().endsWith(suffix)) {
                    n++;
                }
            }
        }
        return n;
    }

    private int countCaches(String suffix) {
        int n = 0;
        File[] fs = new File(ROOT_DIR).listFiles();
        if (fs != null) {
            for (int i = 0; i < fs.length; i++) {
                if (fs[i].isDirectory()) {
                    File[] sub = fs[i].listFiles();
                    if (sub != null) {
                        for (int k = 0; k < sub.length; k++) {
                            if (sub[k].getName().endsWith(suffix)) {
                                n++;
                            }
                        }
                    }
                } else if (fs[i].getName().endsWith(suffix)) {
                    n++;
                }
            }
        }
        return n;
    }

    private int clearCaches(String suffix) {
        int n = 0;
        File[] fs = new File(ROOT_DIR).listFiles();
        if (fs != null) {
            for (int i = 0; i < fs.length; i++) {
                if (fs[i].isDirectory()) {
                    File[] sub = fs[i].listFiles();
                    if (sub != null) {
                        for (int k = 0; k < sub.length; k++) {
                            if (sub[k].getName().endsWith(suffix) && sub[k].delete()) {
                                n++;
                            }
                        }
                    }
                }
            }
        }
        File gdos = new File(GDOS_DIR);
        File[] g = gdos.listFiles();
        if (g != null) {
            for (int i = 0; i < g.length; i++) {
                if (g[i].getName().endsWith(suffix) && g[i].delete()) {
                    n++;
                }
            }
        }
        return n;
    }
}
