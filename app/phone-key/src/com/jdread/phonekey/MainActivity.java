package com.jdread.phonekey;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * JDRead 手机遥控（中转站）
 * ========================
 * 手机做两件事：
 *   ① 把自己注册成一把**经典蓝牙 HID 键盘**（BluetoothHidDevice，API 29+），
 *      连上 JDRead——对阅读器来说它只是一把普通键盘，阅读器**零改动**；
 *   ② 接收「BLE 翻页器」的按键（翻页器连到手机后，按键以 KeyEvent 到达本 App）
 *      并转发给阅读器 —— 翻页器 → 手机 → 阅读器 的中转链路。
 */
public class MainActivity extends Activity {

    // ---- 标准键盘 HID 报告描述符（含 Report ID=1）----
    // Global: UsagePage(GenDesktop) → Usage(Keyboard) → App Collection
    //   ReportID(1); UsagePage(KeyCodes); Modifiers(E0..E7, 1bit×8); Const(8bit);
    //   6×8bit 键数组(0..101)
    private static final byte[] REPORT_DESC = {
        0x05, 0x01, 0x09, 0x06, (byte) 0xA1, 0x01,
        (byte) 0x85, 0x01,
        0x05, 0x07, 0x19, (byte) 0xE0, 0x29, (byte) 0xE7,
        0x15, 0x00, 0x25, 0x01, 0x75, 0x01, (byte) 0x95, 0x08,
        (byte) 0x81, 0x02,
        0x75, 0x08, (byte) 0x95, 0x01, (byte) 0x81, 0x01,
        0x05, 0x07, 0x19, 0x00, 0x29, 0x65,
        0x15, 0x00, 0x25, 0x65, 0x75, 0x08, (byte) 0x95, 0x06,
        (byte) 0x81, 0x00,
        (byte) 0xC0,
    };

    private static final byte REPORT_ID = 1;
    // HID Usage（键盘区）：上=0x52 下=0x51 左=0x50 右=0x4F 回车=0x28 ESC=0x29
    private static final byte K_UP = 0x52, K_DOWN = 0x51, K_LEFT = 0x50,
            K_RIGHT = 0x4F, K_OK = 0x28, K_BACK = 0x29;

    private BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private BluetoothDevice reader;
    private volatile boolean registered = false;
    private TextView status;
    private final Executor exec = Executors.newSingleThreadExecutor();

    // ---------------- 生命周期 ----------------

    @SuppressLint("MissingPermission")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();

        BluetoothManager bm = (BluetoothManager) getSystemService(android.content.Context.BLUETOOTH_SERVICE);
        adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null) {
            say("本机没有蓝牙"); return;
        }
        if (checkSelfPermission("android.permission.BLUETOOTH_CONNECT")
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"}, 1);
            return;
        }
        startHid();
    }

    /** P85e：阅读器睡眠会断 BT（Onyx 电源策略），唤醒后 BT 恢复——
     *  回到前台时自动补一次重连，免得用户手点「重连」。 */
    @SuppressLint("MissingPermission")
    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null && adapter.isEnabled() && hid != null) {
            findReader();
        }
    }

    @SuppressLint("MissingPermission")
    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] g) {
        if (code == 1 && g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) {
            startHid();
        } else {
            say("没有蓝牙权限，无法工作");
        }
    }

    @SuppressLint("MissingPermission")
    private void startHid() {
        if (adapter == null || !adapter.isEnabled()) {
            say("蓝牙没开：请先在系统设置里打开蓝牙"); return;
        }
        if (hid != null) {
            findReader(); return;
        }
        say("注册 HID 键盘服务…");
        adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            @Override
            public void onServiceConnected(int profile, BluetoothProfile proxy) {
                hid = (BluetoothHidDevice) proxy;
                android.bluetooth.BluetoothHidDeviceAppSdpSettings sdp =
                        new android.bluetooth.BluetoothHidDeviceAppSdpSettings(
                                "JDRead Keys", "phone relay", "JDRead project",
                                (byte) 0x40, REPORT_DESC);    // 0x40 = keyboard 子类
                boolean ok = hid.registerApp(sdp, null, null, exec, callback);
                runOnUiThread(new Runnable() { public void run() {
                        say(ok
                                ? "HID 就绪。到阅读器蓝牙里连接本手机（设备名 JDRead Keys）"
                                : "HID 注册失败（本机可能不支持设备角色）"); }});
                findReader();
            }

            @Override
            public void onServiceDisconnected(int profile) {
                hid = null;
                registered = false;
                runOnUiThread(new Runnable() { public void run() { say("蓝牙服务断开，点「重连」"); }});
            }
        }, BluetoothProfile.HID_DEVICE);
    }

    // ---------------- HID 回调 ----------------

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean registered) {
            MainActivity.this.registered = registered;
            if (registered) {
                findReader();
            }
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onConnectionStateChanged(BluetoothDevice d, int state) {
            if (state == BluetoothProfile.STATE_CONNECTED) {
                reader = d;
                runOnUiThread(new Runnable() { public void run() {
                        say("已连接阅读器：" + safeName(d) + " —— 可以用了"); }});
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (reader == d) reader = null;
                runOnUiThread(new Runnable() { public void run() { say("与阅读器断开（点「重连」）"); }});
            }
        }
    };

    // ---------------- 发送 ----------------

    private void sendKey(byte usage) {
        BluetoothHidDevice h = hid;
        BluetoothDevice d = reader;
        if (h == null || d == null) {
            runOnUiThread(new Runnable() { public void run() { say("未连接阅读器（点「重连」）"); }});
            return;
        }
        byte[] press = {REPORT_ID, 0, 0, usage, 0, 0, 0, 0, 0};
        byte[] release = {REPORT_ID, 0, 0, 0, 0, 0, 0, 0, 0};
        try {
            h.sendReport(d, REPORT_ID, press);
            Thread.sleep(30);
            h.sendReport(d, REPORT_ID, release);
        } catch (Throwable t) {
            runOnUiThread(new Runnable() { public void run() { say("发送失败：" + t); }});
        }
    }

    // ---------------- 翻页器中转（按键到达本 App 就转发）----------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        Integer k = mapKey(e.getKeyCode());
        if (k != null) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() <= 1) {
                final byte u = (byte) (int) k;
                new Thread(new Runnable() { public void run() { sendKey(u); }}).start();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private Integer mapKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_VOLUME_UP:
                return (int) K_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                return (int) K_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return (int) K_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return (int) K_RIGHT;
            case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_SPACE:
                return (int) K_OK;
            case KeyEvent.KEYCODE_BACK: case KeyEvent.KEYCODE_ESCAPE:
                return (int) K_BACK;
            default:
                return null;
        }
    }

    // ---------------- 辅助 ----------------

    @SuppressLint("MissingPermission")
    private void findReader() {
        if (adapter == null || hid == null || !registered) return;
        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        if (bonded == null) return;
        for (BluetoothDevice d : bonded) {
            String n = safeName(d);
            if (n != null && n.toLowerCase().contains("jdread")) {
                runOnUiThread(new Runnable() { public void run() {
                    say("发现已配对的阅读器：" + n + "，尝试连接…"); }});
                hid.connect(d);
                return;
            }
        }
        runOnUiThread(new Runnable() { public void run() {
                    say("还没配对：请先在阅读器蓝牙里连接本手机（名字 JDRead Keys）"); }});
    }

    @SuppressLint("MissingPermission")
    private String safeName(BluetoothDevice d) {
        try {
            String n = d.getName();
            return n == null ? d.getAddress() : n;
        } catch (Throwable t) {
            return "设备";
        }
    }

    private void say(String s) {
        runOnUiThread(new Runnable() { public void run() { status.setText(s); }});
    }

    // ---------------- 界面（纯代码，无资源文件）----------------

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0f1115"));
        root.setPadding(dp(14), dp(18), dp(14), dp(14));

        TextView title = new TextView(this);
        title.setText("JDRead 手机遥控");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title, wide());

        status = new TextView(this);
        status.setText("初始化…");
        status.setTextColor(Color.parseColor("#9fe1cb"));
        status.setTextSize(14);
        status.setPadding(dp(4), dp(12), dp(4), dp(12));
        root.addView(status, wide());

        root.addView(row(cell("↑", K_UP), cell("OK", K_OK), cell("↓", K_DOWN)));
        root.addView(row(cell("←", K_LEFT), cell("重连", (byte) 0), cell("→", K_RIGHT)));

        TextView tip = new TextView(this);
        tip.setText("① 阅读器与手机蓝牙配对一次（阅读器蓝牙页里连接本手机，名字 JDRead Keys）\n"
                + "② 本 App 保持前台（翻页器的按键只有前台能收到）\n"
                + "③ 翻页器按键模式选「方向键 / 翻页键」（音量键浏览器之外也无法转发音量）\n"
                + "按键：↑↓←→ = 翻页与移动，OK = 确定，「重连」= 重试 HID 连接");
        tip.setTextColor(Color.parseColor("#6b7280"));
        tip.setTextSize(12);
        tip.setPadding(dp(4), dp(14), dp(4), 0);
        root.addView(tip, wide());

        setContentView(root);
    }

    private LinearLayout row(LinearLayout... cells) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (LinearLayout c : cells) {
            row.addView(c, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return row;
    }

    private LinearLayout cell(final String label, final byte key) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(4), dp(4), dp(4), dp(4));
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(24);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.parseColor("#1a1f29"));
        b.setAllCaps(false);
        b.setPadding(0, dp(22), 0, dp(22));
        if (key != 0) {
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                new Thread(new Runnable() { public void run() { sendKey(key); }}).start();
            }});
        } else {
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { startHid(); }});     // 「重连」
        }
        box.addView(b, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    private LinearLayout.LayoutParams wide() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
