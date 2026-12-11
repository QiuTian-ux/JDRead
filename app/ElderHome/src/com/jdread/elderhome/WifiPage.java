package com.jdread.elderhome;

import android.content.Context;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 自研 WiFi 页（墨水屏风格，绝不调用 Android 原生 WiFi 界面，也不弹系统对话框）
 *
 * 结构：< 设置 / 网络 → WiFi → [WiFi 开关] [重新扫描] → 网络列表 → 提示
 *   网络行：左「★★★★☆ SSID」 右「已连接 / 已保存 / 开放 / 需密码」
 *   确定键：连接（加密且没保存过 → 进自研密码键盘页）
 *   长按确定：忘记网络（第一次长按先提示，再长按一次才真的忘记，不用系统弹窗）
 */
final class WifiPage implements Page {

    private final HomeActivity host;
    private final WifiManager wifi;
    private final LinearLayout root = null;   // 占位，实际在下方构造
    private LinearLayout page;
    private Ui.KeyListView list;
    private RowAdapter adapter;
    private TextView hintView;
    private String flash = "";            // 页内提示（5 秒内优先显示，不用系统 Toast）
    private long flashAt = 0;

    private final List<RowAdapter.Item> rows = new ArrayList<RowAdapter.Item>();
    private final List<Net> nets = new ArrayList<Net>();
    private String armedForget = "";      // 已按过一次长按的网络（再按一次才忘记）
    private long armedAt = 0;
    private final Handler handler = new Handler();
    private int scanTick = 0;

    private static final class Net {
        String ssid = "";
        int level = 0;
        boolean saved = false;
        boolean connected = false;
        boolean open = false;
        int netId = -1;
    }

    WifiPage(HomeActivity host) {
        this.host = host;
        this.wifi = (WifiManager) host.getSystemService(Context.WIFI_SERVICE);
        build();
    }

    public String title() {
        return "WiFi";
    }

    public View view() {
        return page;
    }

    private void build() {
        page = Ui.page(host);
        page.addView(Ui.crumb(host, "设置 › 网络 › WiFi"));
        page.addView(Ui.pageTitle(host, "WiFi"));

        adapter = new RowAdapter(host);
        list = new Ui.KeyListView(host);
        list.setBackgroundColor(android.graphics.Color.WHITE);
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(host, Ui.ROW_GAP));
        list.setAdapter(adapter);
        list.setFocusableInTouchMode(true);
        list.setClick(new Ui.KeyListView.Click() {
            public void onPick(int position) {
                onPickRow(position);
            }

            public void onHold(int position) {
                askForget(position);
            }
        });
        page.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        hintView = Ui.hint(host, "上下选择 · 确定连接 · 长按确定忘记（改密码=先忘记再重连） · 返回在首行");
        page.addView(hintView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ---------------- 刷新 ----------------

    public void onShow() {
        refresh();
        list.setFocusableInTouchMode(true);
        if (list.getSelectedItemPosition() < 0) {
            list.setSelection(0);
        }
        list.requestFocus();
        list.requestFocusFromTouch();
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 1500);
    }

    void onHide() {
        handler.removeCallbacks(tick);
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            if (host.currentPage() != WifiPage.this) {
                return;
            }
            scanTick++;
            if (scanTick % 3 == 0) {
                try {
                    wifi.startScan();
                } catch (Throwable t) {
                    // ignore
                }
            }
            refresh();
            handler.postDelayed(this, 2000);
        }
    };

    private void refresh() {
        int keep = list.getSelectedItemPosition();
        boolean enabled = false;
        String connected = "";
        try {
            enabled = wifi.isWifiEnabled();
            WifiInfo info = wifi.getConnectionInfo();
            if (info != null && info.getSSID() != null) {
                connected = WifiUtil.cleanSsid(info.getSSID());
            }
        } catch (Throwable t) {
            // ignore
        }

        rows.clear();
        // 5 键操作：首行 = 「← 返回设置」（没有返回键也能退出本页；行号对 pick 统一减 1）
        rows.add(RowAdapter.Item.of("← 返回设置", "确定键"));
        RowAdapter.Item sw = RowAdapter.Item.of("WiFi 开关", enabled ? "已开启" : "已关闭");
        rows.add(sw);
        RowAdapter.Item rescan = RowAdapter.Item.of("重新扫描", enabled ? "确定键开始扫描" : "先打开 WiFi");
        rows.add(rescan);

        nets.clear();
        if (enabled) {
            nets.addAll(collect(connected));
            for (int i = 0; i < nets.size(); i++) {
                Net n = nets.get(i);
                RowAdapter.Item it = RowAdapter.Item.of(stars(n.level) + "  " + n.ssid, status(n));
                rows.add(it);
            }
            if (nets.isEmpty()) {
                RowAdapter.Item empty = RowAdapter.Item.of("（正在扫描…）", "");
                rows.add(empty);
            }
        } else {
            RowAdapter.Item off = RowAdapter.Item.of("WiFi 已关闭", "确定键打开");
            rows.add(off);
        }
        adapter.setItems(rows);
        if (keep >= 0 && keep < rows.size()) {
            list.setSelection(keep);
        }
        String now = connected.length() > 0 ? ("已连接 " + connected) : (enabled ? "未连接" : "已关闭");
        String status = "当前：" + now + " · 确定连接 · 长按确定键忘记网络";
        if (flash.length() > 0 && System.currentTimeMillis() - flashAt < 5000) {
            hintView.setText(flash);
        } else {
            flash = "";
            hintView.setText(status);
        }
    }

    /** 页内提示：不用系统 Toast，信息直接写在底部提示行（墨水屏更省刷新） */
    private void say(String text) {
        flash = text;
        flashAt = System.currentTimeMillis();
        if (hintView != null) {
            hintView.setText(text);
        }
    }

    private List<Net> collect(String connectedSsid) {
        List<Net> out = new ArrayList<Net>();
        List<String> savedSsids = new ArrayList<String>();
        try {
            List<WifiConfiguration> cfgs = wifi.getConfiguredNetworks();
            if (cfgs != null) {
                for (int i = 0; i < cfgs.size(); i++) {
                    String s = WifiUtil.cleanSsid(cfgs.get(i).SSID);
                    if (s.length() == 0) {
                        continue;
                    }
                    savedSsids.add(s);
                }
            }
        } catch (Throwable t) {
            // ignore
        }
        try {
            List<ScanResult> results = wifi.getScanResults();
            if (results == null) {
                return out;
            }
            Collections.sort(results, new Comparator<ScanResult>() {
                public int compare(ScanResult a, ScanResult b) {
                    return b.level - a.level;
                }
            });
            for (int i = 0; i < results.size(); i++) {
                ScanResult r = results.get(i);
                if (r.SSID == null || r.SSID.length() == 0) {
                    continue;
                }
                boolean dup = false;
                for (int k = 0; k < out.size(); k++) {
                    if (out.get(k).ssid.equals(r.SSID)) {
                        dup = true;
                        break;
                    }
                }
                if (dup) {
                    continue;
                }
                Net n = new Net();
                n.ssid = r.SSID;
                n.level = r.level;
                n.saved = savedSsids.contains(r.SSID);
                n.connected = r.SSID.equals(connectedSsid);
                String cap = r.capabilities == null ? "" : r.capabilities;
                n.open = !(cap.contains("WPA") || cap.contains("WEP") || cap.contains("PSK")
                        || cap.contains("EAP"));
                n.netId = netIdOf(r.SSID);
                out.add(n);
            }
        } catch (Throwable t) {
            // ignore
        }
        return out;
    }

    private int netIdOf(String ssid) {
        try {
            List<WifiConfiguration> cfgs = wifi.getConfiguredNetworks();
            if (cfgs == null) {
                return -1;
            }
            for (int i = 0; i < cfgs.size(); i++) {
                WifiConfiguration c = cfgs.get(i);
                String s = WifiUtil.cleanSsid(c.SSID);
                if (ssid.equals(s)) {
                    return c.networkId;
                }
            }
        } catch (Throwable t) {
            // ignore
        }
        return -1;
    }

    private static String stars(int level) {
        int n = 1;
        try {
            n = WifiManager.calculateSignalLevel(level, 5);
        } catch (Throwable t) {
            n = level > -50 ? 5 : (level > -60 ? 4 : (level > -70 ? 3 : (level > -80 ? 2 : 1)));
        }
        n = Math.max(1, Math.min(5, n));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            sb.append(i < n ? '★' : '☆');
        }
        return sb.toString();
    }

    private String status(Net n) {
        if (n.connected) {
            return "已连接";
        }
        if (n.saved) {
            return "已保存·确定改密";
        }
        return n.open ? "开放" : "需密码";
    }

    // ---------------- 交互 ----------------

    private void onPickRow(int position) {
        if (position < 0 || position >= rows.size()) {
            return;
        }
        if (armedForget.length() > 0) {
            armedForget = "";       // 按了别的行就取消「忘记」待确认状态
        }
        if (position == 0) {                    // ← 返回设置
            host.back();
            return;
        }
        if (position == 1) {
            try {
                wifi.setWifiEnabled(!wifi.isWifiEnabled());
            } catch (Throwable t) {
                say("WiFi 开关失败：" + t.getMessage());
            }
            refresh();
            return;
        }
        if (position == 2) {                    // 重新扫描
            try {
                wifi.startScan();
                say("正在扫描…");
            } catch (Throwable t) {
                say("扫描失败：" + t.getMessage());
            }
            return;
        }
        int idx = position - 3;
        if (idx < 0 || idx >= nets.size()) {
            if (!wifi.isWifiEnabled()) {
                try {
                    wifi.setWifiEnabled(true);
                } catch (Throwable t) {
                    // ignore
                }
            }
            return;
        }
        connect(nets.get(idx));
    }

    private void connect(Net n) {
        try {
            // 已保存的网络也进密码页：改密码的场景（家里改了 WiFi 密码）直接重输即可，
            // addNetwork 同名 SSID 会覆盖旧配置；连「已连接」的也允许进，方便主动改密。
            if (n.open) {
                WifiConfiguration cfg = new WifiConfiguration();
                cfg.SSID = "\"" + n.ssid + "\"";
                cfg.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                int id = wifi.addNetwork(cfg);
                if (id < 0) {
                    say("添加失败：这个网络可能已有同名配置");
                    return;
                }
                wifi.saveConfiguration();
                wifi.disconnect();
                wifi.enableNetwork(id, true);
                wifi.reconnect();
                say("正在连接：" + n.ssid);
                return;
            }
            host.pushPage(new WifiPwdPage(host, this, n.ssid));
        } catch (Throwable t) {
            say("连接失败：" + t.getMessage());
        }
    }

    /** 被密码页回调：拿到密码后真正连网 */
    void connectWithPassword(String ssid, String password) {
        try {
            WifiConfiguration cfg = new WifiConfiguration();
            cfg.SSID = "\"" + ssid + "\"";
            cfg.preSharedKey = "\"" + password + "\"";
            int id = wifi.addNetwork(cfg);
            if (id < 0) {
                say("保存失败：密码可能不对，或已有同名配置");
                return;
            }
            wifi.saveConfiguration();
            wifi.disconnect();
            wifi.enableNetwork(id, true);
            wifi.reconnect();
            say("正在连接：" + ssid);
        } catch (Throwable t) {
            say("连接失败：" + t.getMessage());
        }
    }

    private void forget(Net n) {
        try {
            int id = netIdOf(n.ssid);
            if (id < 0) {
                say("这个网络没有保存过，不用忘记");
                return;
            }
            wifi.removeNetwork(id);
            wifi.saveConfiguration();
            say("已忘记：" + n.ssid + " · 确定重输密码即可改密");
            armedForget = "";
            refresh();
        } catch (Throwable t) {
            say("忘记失败：" + t.getMessage());
        }
    }

    /** 长按确定键 = 忘记网络（第一次先提示，5 秒内再长按一次才真的忘记，不用系统弹窗） */
    private void askForget(int position) {
        int idx = position - 3;
        if (idx < 0 || idx >= nets.size()) {
            return;
        }
        Net n = nets.get(idx);
        long now = System.currentTimeMillis();
        if (n.ssid.equals(armedForget) && now - armedAt < 5000) {
            forget(n);
            armedForget = "";
            return;
        }
        armedForget = n.ssid;
        armedAt = now;
        hintView.setText("再长按一次确定键：忘记「" + n.ssid + "」 · 按别的行取消");
    }

    public boolean onKey(int keyCode, KeyEvent event) {
        return false;
    }

    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return false;
    }

    // ---------------- 自研密码键盘页 ----------------

    /** 数字/符号/字母三套键盘，方向键在网格里走，确定键输入字符 */
    static final class WifiPwdPage implements Page {

        private final HomeActivity host;
        private final WifiPage parent;
        private final String ssid;
        private final StringBuilder pwd = new StringBuilder();
        private LinearLayout page;
        private LinearLayout gridRowHolder;
        private TextView pwdView;
        private TextView hint;
        private boolean lower = true;
        private boolean letterMode = false;

        WifiPwdPage(HomeActivity host, WifiPage parent, String ssid) {
            this.host = host;
            this.parent = parent;
            this.ssid = ssid;
            build();
        }

        public String title() {
            return "输入密码";
        }

        public View view() {
            return page;
        }

        public void onShow() {
            render();
        }

        private void build() {
            page = Ui.page(host);
            page.addView(Ui.crumb(host, "设置 › 网络 › WiFi › 密码"));
            page.addView(Ui.pageTitle(host, "连接 " + Ui.ellipsize(ssid, 26)));

            LinearLayout box = new LinearLayout(host);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackgroundResource(R.drawable.row_bg);
            box.setPadding(Ui.dp(host, 14), Ui.dp(host, 10), Ui.dp(host, 14), Ui.dp(host, 10));
            TextView label = Ui.tv(host, "密码", Ui.S_SUB, false);
            box.addView(label);
            pwdView = Ui.tv(host, "", Ui.S_TITLE, true);
            pwdView.setSingleLine(false);
            box.addView(pwdView);
            page.addView(box, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            gridRowHolder = Ui.vbox(host);
            page.addView(gridRowHolder, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            hint = Ui.hint(host, "方向键选字符 · 确定输入 · 选到「返回」再确定可退出");
            page.addView(hint, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        private void render() {
            pwdView.setText(pwd.length() == 0 ? "（还没输入）" : pwd.toString());
            gridRowHolder.removeAllViews();

            String[][] grid = letterMode
                    ? (lower ? lettersLower() : lettersUpper())
                    : digitsAndSymbols();
            for (int r = 0; r < grid.length; r++) {
                LinearLayout line = new LinearLayout(host);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setGravity(Gravity.CENTER);
                for (int c2 = 0; c2 < grid[r].length; c2++) {
                    final String ch = grid[r][c2];
                    TextView k = Ui.key(host, ch, 80, 56);
                    k.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            pwd.append(ch);
                            render();
                        }
                    });
                    line.addView(k);
                }
                gridRowHolder.addView(line, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }
            // 功能键
            LinearLayout actions = new LinearLayout(host);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.CENTER);
            actions.addView(actionKey("删除", new Runnable() {
                public void run() {
                    if (pwd.length() > 0) {
                        pwd.deleteCharAt(pwd.length() - 1);
                    }
                    render();
                }
            }, 88));
            actions.addView(actionKey("返回", new Runnable() {
            public void run() {
                host.back();                        // P14：五个键没有返回键，输入页也要能给出口
            }
        }, 90));
        actions.addView(actionKey("清空", new Runnable() {
                public void run() {
                    pwd.setLength(0);
                    render();
                }
            }, 88));
            actions.addView(actionKey(letterMode ? "数字符号" : "字母", new Runnable() {
                public void run() {
                    letterMode = !letterMode;
                    render();
                }
            }, 100));
            if (letterMode) {
                actions.addView(actionKey(lower ? "大写" : "小写", new Runnable() {
                    public void run() {
                        lower = !lower;
                        render();
                    }
                }, 88));
            }
            actions.addView(actionKey("连接", new Runnable() {
                public void run() {
                    if (pwd.length() == 0) {
                        hint.setText("先输入密码，再按连接");
                        return;
                    }
                    parent.connectWithPassword(ssid, pwd.toString());
                    host.back();
                }
            }, 88));
            gridRowHolder.addView(actions, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            // 让第一排第一个键拿到焦点
            if (gridRowHolder.getChildCount() > 0) {
                LinearLayout first = (LinearLayout) gridRowHolder.getChildAt(0);
                if (first.getChildCount() > 0) {
                    first.getChildAt(0).requestFocus();
                }
            }
        }

        private TextView actionKey(String label, final Runnable action, int widthDp) {
            TextView k = Ui.key(host, label, widthDp, 52);
            k.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    action.run();
                }
            });
            return k;
        }

        private static String[][] digitsAndSymbols() {
            return new String[][] {
                { "1", "2", "3", "4", "5", "6" },
                { "7", "8", "9", "0", "-", "_" },
                { ".", "@", "#", "$", "%", "&" },
                { "+", "=", "/", ":", ";", "?" },
            };
        }

        private static String[][] lettersLower() {
            return new String[][] {
                { "a", "b", "c", "d", "e", "f" },
                { "g", "h", "i", "j", "k", "l" },
                { "m", "n", "o", "p", "q", "r" },
                { "s", "t", "u", "v", "w", "x" },
                { "y", "z", "1", "2", "3", "4" },
            };
        }

        private static String[][] lettersUpper() {
            return new String[][] {
                { "A", "B", "C", "D", "E", "F" },
                { "G", "H", "I", "J", "K", "L" },
                { "M", "N", "O", "P", "Q", "R" },
                { "S", "T", "U", "V", "W", "X" },
                { "Y", "Z", "5", "6", "7", "8" },
            };
        }

        public boolean onKey(int keyCode, KeyEvent event) {
            return false;
        }

        public boolean onKeyUp(int keyCode, KeyEvent event) {
            return false;
        }
    }
}
