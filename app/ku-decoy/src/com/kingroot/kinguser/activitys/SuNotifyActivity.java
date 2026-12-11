package com.kingroot.kinguser.activitys;

import android.app.Activity;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.TextView;

import com.kingroot.kinguser.KrProbe;
import com.kingroot.kinguser.StealAuth;
import com.kingroot.kinguser.SuRequestService;
import com.kingroot.kinguser.receiver.SuRequestReceiver;

/**
 * 启动页：把运行时 receiver 挂上 + 拉起常驻服务，然后留在屏幕上等 adb 侧调 su。
 *
 * 为什么要运行时注册：ku.sud 发广播时可能带 FLAG_RECEIVER_REGISTERED_ONLY，
 * 那样清单里声明的 receiver 收不到，只有运行时 registerReceiver 的那份才收得到。
 * 两处都挂上，哪种情况都能应答。
 */
public class SuNotifyActivity extends Activity {

    private SuRequestReceiver runtimeReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView tv = new TextView(this);
        tv.setText("KU 应答器已启动\n（重定向授权 → ALLOW）\n可以用 adb 调 su 了");
        tv.setTextColor(Color.BLACK);
        tv.setBackgroundColor(Color.WHITE);
        tv.setTextSize(22.0f);
        tv.setGravity(Gravity.CENTER);
        setContentView(tv);

        try {
            runtimeReceiver = new SuRequestReceiver();
            IntentFilter filter = new IntentFilter("com.kingroot.kinguser.SU_REQUEST");
            filter.addAction("com.kingroot.kinguser.SU_REQUEST");
            registerReceiver(runtimeReceiver, filter);
            Log.i(SuRequestReceiver.TAG, "运行时 receiver 已注册");
        } catch (Throwable t) {
            Log.e(SuRequestReceiver.TAG, "注册运行时 receiver 失败", t);
        }

        // 抢答器：持续监视 su 的授权 socket（60 秒）
        StealAuth.watch(60);

        // 开一个线程直接探测 KingRoot 守护进程（krfcommd）的 socket
        new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(500);
                } catch (Throwable ignored) {
                }
                KrProbe.runAll();
            }
        }).start();

        try {
            startService(new Intent(this, SuRequestService.class));
            Log.i(SuRequestReceiver.TAG, "常驻服务已启动");
        } catch (Throwable t) {
            Log.e(SuRequestReceiver.TAG, "启动服务失败", t);
        }
    }

    @Override
    protected void onDestroy() {
        try {
            if (runtimeReceiver != null) {
                unregisterReceiver(runtimeReceiver);
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
