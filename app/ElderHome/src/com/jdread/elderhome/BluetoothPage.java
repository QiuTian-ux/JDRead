package com.jdread.elderhome;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 自研蓝牙页（墨水屏 + 按键，除系统配对码窗口外不出任何系统界面）
 *
 * 结构：< 设置 / 网络 → 蓝牙 → [蓝牙开关] [重新扫描] → 已配对设备 / 附近设备 → 提示
 *   行样式与 WiFi 页一致：左「设备名」右「已连接 / 已配对 / 新设备」
 *   确定键：开关 / 扫描 / 连接（已配对） / 配对（新设备）
 *   长按确定键：取消配对（第一次先提示，5 秒内再长按一次才执行）
 *
 * 例外说明：HID 键盘这类设备配对时 Android 4.4 会弹一次系统配对码窗口，这是系统行为，
 *           无法用普通 App 完全避免（4.4 的 setPairingConfirmation/setPin 需要系统权限）。
 */
final class BluetoothPage implements Page {

    private static final int PROFILE_HEADSET = 1;
    private static final int PROFILE_A2DP = 2;
    private static final int PROFILE_INPUT = 4;

    private final HomeActivity host;
    private final BluetoothAdapter adapter;
    private LinearLayout page;
    private Ui.KeyListView list;
    private RowAdapter adapterRows;
    private TextView hintView;

    private final List<RowAdapter.Item> rows = new ArrayList<RowAdapter.Item>();
    private final List<BluetoothDevice> rowDevice = new ArrayList<BluetoothDevice>();
    private final Map<String, Integer> rssi = new HashMap<String, Integer>();
    private final Map<Integer, BluetoothProfile> proxies = new HashMap<Integer, BluetoothProfile>();

    private String flash = "";
    private long flashAt = 0;
    private String armedUnpair = "";
    private long armedAt = 0;
    private boolean receiverOn = false;
    private boolean dirty = false;      // 广播触发的待刷新标记
    private int lastBonded = 0;
    private int lastFound = 0;
    private final Handler handler = new Handler();

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (action == null) {
                return;
            }
            if (BluetoothDevice.ACTION_FOUND.equals(action)) {
                BluetoothDevice d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (d != null && d.getAddress() != null) {
                    rssi.put(d.getAddress(), Integer.valueOf(
                            intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, (short) -70)));
                }
                dirty = true;      // 墨水屏：广播只记状态，界面统一等 tick 刷新，别扫一次刷十次
                return;
            }
            if (BluetoothDevice.ACTION_PAIRING_REQUEST.equals(action)) {
                // 尽量把系统配对弹窗压掉（4.4 上唯一合法手段；压不掉也不影响使用）
                try {
                    BluetoothDevice d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    // setPairingConfirmation 在 API19 是公开方法（只需 BLUETOOTH_ADMIN）；
                    // 需要输入配对码的设备仍会走系统窗口，这里压不掉就如实提示。
                    d.setPairingConfirmation(true);
                    abortBroadcast();
                    flash("正在配对「" + name(d) + "」：若系统弹出配对码窗口，请按提示确认");
                } catch (Throwable t) {
                    flash("正在配对：请在系统弹出的配对窗口里确认");
                }
                dirty = true;
                return;
            }
            dirty = true;
        }
    };

    private final BluetoothProfile.ServiceListener proxyListener = new BluetoothProfile.ServiceListener() {
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            proxies.put(Integer.valueOf(profile), proxy);
        }

        public void onServiceDisconnected(int profile) {
            proxies.remove(Integer.valueOf(profile));
        }
    };

    BluetoothPage(HomeActivity host) {
        this.host = host;
        this.adapter = BluetoothAdapter.getDefaultAdapter();
        build();
    }

    public String title() {
        return "蓝牙";
    }

    public View view() {
        return page;
    }

    private void build() {
        page = Ui.page(host);
        page.addView(Ui.crumb(host, "设置 › 网络 › 蓝牙"));
        page.addView(Ui.pageTitle(host, "蓝牙"));

        adapterRows = new RowAdapter(host);
        list = new Ui.KeyListView(host);
        list.setBackgroundColor(android.graphics.Color.WHITE);
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(host, Ui.ROW_GAP));
        list.setAdapter(adapterRows);
        list.setFocusableInTouchMode(true);
        list.setClick(new Ui.KeyListView.Click() {
            public void onPick(int position) {
                onPickRow(position);
            }

            public void onHold(int position) {
                askUnpair(position);
            }
        });
        page.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        hintView = Ui.hint(host, "上下选择 · 确定执行 · 长按取消配对 · 返回在首行");
        page.addView(hintView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ---------------- 生命周期 ----------------

    public void onShow() {
        registerReceiver();
        requestProxies();
        refresh();
        list.setFocusableInTouchMode(true);
        if (list.getSelectedItemPosition() < 0) {
            list.setSelection(0);
        }
        list.requestFocus();
        list.requestFocusFromTouch();
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 2500);
    }

    void onHide() {
        handler.removeCallbacks(tick);
        try {
            if (adapter != null && adapter.isDiscovering()) {
                adapter.cancelDiscovery();
            }
        } catch (Throwable t) {
            // ignore
        }
        unregisterReceiver();
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            if (host.currentPage() != BluetoothPage.this) {
                return;
            }
            if (dirty) {
                dirty = false;
                refresh();
            }
            handler.postDelayed(this, 3000);
        }
    };

    private void registerReceiver() {
        if (receiverOn) {
            return;
        }
        try {
            IntentFilter f = new IntentFilter();
            f.addAction(BluetoothDevice.ACTION_FOUND);
            f.addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED);
            f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
            f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
            f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
            f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
            f.addAction(BluetoothDevice.ACTION_PAIRING_REQUEST);
            host.registerReceiver(receiver, f);
            receiverOn = true;
        } catch (Throwable t) {
            receiverOn = false;
        }
    }

    private void unregisterReceiver() {
        if (!receiverOn) {
            return;
        }
        try {
            host.unregisterReceiver(receiver);
        } catch (Throwable t) {
            // ignore
        }
        receiverOn = false;
    }

    /** 异步请求 A2DP / 耳机 / HID 三个 profile 代理（拿到后就能判断「已连接」并能主动连接） */
    private void requestProxies() {
        if (adapter == null || !enabled()) {
            return;
        }
        int[] want = new int[] { PROFILE_A2DP, PROFILE_HEADSET, PROFILE_INPUT };
        for (int i = 0; i < want.length; i++) {
            if (proxies.containsKey(Integer.valueOf(want[i]))) {
                continue;
            }
            try {
                adapter.getProfileProxy(host, proxyListener, want[i]);
            } catch (Throwable t) {
                // 这个 profile 不支持就算了
            }
        }
    }

    private boolean enabled() {
        try {
            return adapter != null && adapter.isEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------- 刷新 ----------------

    private void refresh() {
        int keep = list.getSelectedItemPosition();
        rows.clear();
        rowDevice.clear();

        // 5 键操作：首行 = 「← 返回设置」（本页没有返回键也能退出）
        rows.add(RowAdapter.Item.of("← 返回设置", "确定键"));
        rowDevice.add(null);

        if (adapter == null) {
            add("本机没有蓝牙模块", "", null);
            adapterRows.setItems(rows);
            say("这台设备没有蓝牙适配器");
            return;
        }
        requestProxies();

        boolean on = enabled();
        add("蓝牙开关", on ? "已开启" : "已关闭", null);
        add("重新扫描", on ? "确定键开始扫描" : "先打开蓝牙", null);

        List<BluetoothDevice> bonded = new ArrayList<BluetoothDevice>();
        if (on) {
            try {
                Set<BluetoothDevice> set = adapter.getBondedDevices();
                if (set != null) {
                    bonded.addAll(set);
                }
            } catch (Throwable t) {
                // ignore
            }
        }
        Collections.sort(bonded, new Comparator<BluetoothDevice>() {
            public int compare(BluetoothDevice a, BluetoothDevice b) {
                return name(a).compareToIgnoreCase(name(b));
            }
        });
        lastBonded = bonded.size();

        addHeader("已配对设备");
        if (bonded.isEmpty()) {
            add(on ? "（还没有配对的设备）" : "（蓝牙已关闭）", "", null);
        } else {
            for (int i = 0; i < bonded.size(); i++) {
                BluetoothDevice d = bonded.get(i);
                add(Ui.ellipsize(name(d), 22), bondState(d), d);
            }
        }

        List<BluetoothDevice> found = new ArrayList<BluetoothDevice>();
        if (on) {
            String[] addrs = rssi.keySet().toArray(new String[0]);
            for (int i = 0; i < addrs.length; i++) {
                try {
                    BluetoothDevice d = adapter.getRemoteDevice(addrs[i]);
                    if (d != null && d.getBondState() != BluetoothDevice.BOND_BONDED) {
                        found.add(d);
                    }
                } catch (Throwable t) {
                    // ignore
                }
            }
            Collections.sort(found, new Comparator<BluetoothDevice>() {
                public int compare(BluetoothDevice a, BluetoothDevice b) {
                    Integer ra = rssi.get(a.getAddress());
                    Integer rb = rssi.get(b.getAddress());
                    return (rb == null ? -100 : rb.intValue()) - (ra == null ? -100 : ra.intValue());
                }
            });
        }
        lastFound = found.size();

        addHeader("附近设备");
        if (found.isEmpty()) {
            add(on ? "（按「重新扫描」找设备）" : "（蓝牙已关闭）", "", null);
        } else {
            for (int i = 0; i < found.size(); i++) {
                BluetoothDevice d = found.get(i);
                Integer r = rssi.get(d.getAddress());
                add(Ui.ellipsize(name(d), 22), "新设备 " + signal(r), d);
            }
        }

        adapterRows.setItems(rows);
        if (keep >= 0 && keep < rows.size()) {
            list.setSelection(keep);
        }
        say(buildStatus(on, bonded.size(), found.size()));
    }

    private void add(String title, String value, BluetoothDevice d) {
        rows.add(RowAdapter.Item.of(title, value));
        rowDevice.add(d);
    }

    private void addHeader(String text) {
        RowAdapter.Item it = RowAdapter.Item.of(text, "");
        it.header = true;
        rows.add(it);
        rowDevice.add(null);
    }

    private String buildStatus(boolean on, int bonded, int found) {
        return !on ? "蓝牙已关闭 · 确定键打开"
                : ("已配对 " + bonded + " 台 · 发现 " + found + " 台 · 长按取消配对");
    }

    private static String signal(Integer r) {
        if (r == null) {
            return "";
        }
        int v = r.intValue();
        if (v > -60) {
            return "（强）";
        }
        if (v > -75) {
            return "（中）";
        }
        return "（弱）";
    }

    private String name(BluetoothDevice d) {
        String n = null;
        try {
            n = d.getName();
        } catch (Throwable t) {
            // ignore
        }
        if (n == null || n.length() == 0) {
            n = d.getAddress();
        }
        return n == null ? "未知设备" : n;
    }

    private String bondState(BluetoothDevice d) {
        try {
            if (d.getBondState() == BluetoothDevice.BOND_BONDING) {
                return "配对中…";
            }
            return isConnected(d) ? "已连接" : "已配对";
        } catch (Throwable t) {
            return "已配对";
        }
    }

    private boolean isConnected(BluetoothDevice d) {
        int[] want = new int[] { PROFILE_A2DP, PROFILE_HEADSET, PROFILE_INPUT };
        for (int i = 0; i < want.length; i++) {
            BluetoothProfile p = proxies.get(Integer.valueOf(want[i]));
            if (p == null) {
                continue;
            }
            try {
                List<BluetoothDevice> list2 = p.getConnectedDevices();
                if (list2 == null) {
                    continue;
                }
                for (int k = 0; k < list2.size(); k++) {
                    BluetoothDevice c = list2.get(k);
                    if (c != null && c.getAddress() != null
                            && c.getAddress().equals(d.getAddress())) {
                        return true;
                    }
                }
            } catch (Throwable t) {
                // ignore
            }
        }
        return false;
    }

    private void say(String text) {
        if (flash.length() > 0 && System.currentTimeMillis() - flashAt < 5000) {
            hintView.setText(flash);
            return;
        }
        flash = "";
        if (hintView != null) {
            hintView.setText(text);
        }
    }

    private void flash(String text) {
        flash = text;
        flashAt = System.currentTimeMillis();
        if (hintView != null) {
            hintView.setText(text);
        }
    }

    // ---------------- 交互 ----------------

    private void onPickRow(int position) {
        armedUnpair = "";
        if (position == 0) {                    // ← 返回设置
            host.back();
            return;
        }
        if (position == 1) {                    // 蓝牙开关
            toggleBluetooth();
            return;
        }
        if (position == 2) {                    // 重新扫描
            startScan();
            return;
        }
        BluetoothDevice d = deviceAt(position);
        if (d == null) {
            return;
        }
        try {
            if (d.getBondState() == BluetoothDevice.BOND_BONDED) {
                // Android 4.4 普通应用无法主动 connect（A2DP/Headset 的 connect 是 @hide，
                // 栈层还要 BLUETOOTH_PRIVILEGED；HID 连公开类都没有），所以如实告诉用户怎么回连。
                flash("「" + name(d) + "」已配对：键盘/翻页器按一下设备上的键就会自动回连，耳机在系统里重连一次即可");
            } else {
                boolean ok = d.createBond();
                flash(ok ? ("正在配对「" + name(d) + "」：若弹出系统配对码窗口，请在设备上输入后确认")
                        : "配对请求失败：先扫描到设备再试");
            }
        } catch (Throwable t) {
            flash("操作失败：" + t.getMessage());
        }
        refresh();
    }

    private void toggleBluetooth() {
        if (adapter == null) {
            return;
        }
        try {
            if (enabled()) {
                adapter.disable();
                flash("正在关闭蓝牙…");
            } else {
                boolean ok = adapter.enable();
                flash(ok ? "正在打开蓝牙…" : "打开蓝牙失败：缺少 BLUETOOTH_ADMIN 权限");
            }
        } catch (Throwable t) {
            flash("蓝牙开关失败：" + t.getMessage());
        }
        refresh();
    }

    private void startScan() {
        if (adapter == null) {
            return;
        }
        if (!enabled()) {
            flash("先打开蓝牙再扫描");
            return;
        }
        try {
            rssi.clear();
            if (adapter.isDiscovering()) {
                adapter.cancelDiscovery();
            }
            boolean ok = adapter.startDiscovery();
            flash(ok ? "正在扫描附近设备…（约 12 秒，扫到会自动出现在下面）" : "扫描启动失败，稍后再试");
        } catch (Throwable t) {
            flash("扫描失败：" + t.getMessage());
        }
        refresh();
    }

    private BluetoothDevice deviceAt(int position) {
        if (position < 0 || position >= rowDevice.size()) {
            return null;
        }
        return rowDevice.get(position);
    }

    private void askUnpair(int position) {
        BluetoothDevice d = deviceAt(position);
        if (d == null) {
            return;
        }
        try {
            if (d.getBondState() != BluetoothDevice.BOND_BONDED) {
                flash("这个设备还没有配对过，不用取消");
                return;
            }
        } catch (Throwable t) {
            return;
        }
        String key = d.getAddress() == null ? name(d) : d.getAddress();
        long now = System.currentTimeMillis();
        if (key.equals(armedUnpair) && now - armedAt < 5000) {
            armedUnpair = "";
            unpair(d);
            return;
        }
        armedUnpair = key;
        armedAt = now;
        flash("再长按一次确定键：取消配对「" + name(d) + "」 · 按别的行取消");
    }

    private void unpair(BluetoothDevice d) {
        try {
            java.lang.reflect.Method m = d.getClass().getMethod("removeBond");
            Object r = m.invoke(d);
            flash(r instanceof Boolean && ((Boolean) r).booleanValue()
                    ? ("已取消配对：" + name(d)) : "取消配对失败");
        } catch (Throwable t) {
            flash("取消配对失败：" + t.getMessage());
        }
        refresh();
    }

    public boolean onKey(int keyCode, KeyEvent event) {
        return false;
    }

    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return false;
    }
}
