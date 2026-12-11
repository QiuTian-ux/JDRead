package com.kingroot.kinguser;

import android.app.Service;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.IBinder;
import android.util.Log;

import com.kingroot.kinguser.receiver.SuRequestReceiver;

/**
 * 常驻服务：只要它在，运行时 receiver 就一直在（即使界面被切走）。
 * 目的单一——保证 ku.sud 广播过来时有人应答。
 */
public class SuRequestService extends Service {

    private SuRequestReceiver receiver;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            receiver = new SuRequestReceiver();
            IntentFilter filter = new IntentFilter("com.kingroot.kinguser.SU_REQUEST");
            filter.addAction("com.kingroot.kinguser.SU_REQUEST");
            registerReceiver(receiver, filter);
            Log.i(SuRequestReceiver.TAG, "服务里注册了 receiver");
        } catch (Throwable t) {
            Log.e(SuRequestReceiver.TAG, "服务注册 receiver 失败", t);
        }
    }

    @Override
    public void onDestroy() {
        try {
            if (receiver != null) {
                unregisterReceiver(receiver);
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;      // 被杀掉也尽量拉回来
    }
}
