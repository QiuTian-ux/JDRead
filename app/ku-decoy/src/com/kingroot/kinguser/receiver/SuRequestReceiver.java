package com.kingroot.kinguser.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.util.Log;

import java.io.OutputStream;

/**
 * 应答 ku.sud 的授权请求。
 *
 * ku.sud 的流程（从二进制字符串还原）：
 *   1. 自己建一个 socket（名字在广播的 socket extra 里给你）；
 *   2. am broadcast -a com.kingroot.kinguser.SU_REQUEST -n <本组件>
 *      --ei caller_uid / --ei desired_uid / --es desired_cmd / --es socket / --ei version_code / --ei cmd_type；
 *   3. 等你在那个 socket 上回 ALLOW / SUPER_ALLOW / PRETENT_ALLOW / S_DENY。
 *
 * 我们这里一律回 ALLOW（带完整日志，方便按 logcat 迭代握手细节）。
 */
public class SuRequestReceiver extends BroadcastReceiver {

    public static final String TAG = "DSHKU";
    /** 原版有四种回应，ALLOW 是普通放行 */
    public static final String ANSWER = "ALLOW";

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            String socket = intent == null ? null : intent.getStringExtra("socket");
            int caller = intent == null ? -1 : intent.getIntExtra("caller_uid", -1);
            int desired = intent == null ? -1 : intent.getIntExtra("desired_uid", -1);
            String cmd = intent == null ? null : intent.getStringExtra("desired_cmd");
            int versionCode = intent == null ? -1 : intent.getIntExtra("version_code", -1);
            int cmdType = intent == null ? -1 : intent.getIntExtra("cmd_type", -1);
            String action = intent == null ? null : intent.getAction();
            Log.i(TAG, "SU_REQUEST action=" + action + " socket=" + socket + " caller_uid=" + caller
                    + " desired_uid=" + desired + " cmd=" + cmd + " version_code=" + versionCode
                    + " cmd_type=" + cmdType);

            boolean ok = false;
            ok = reply(socket, LocalSocketAddress.Namespace.ABSTRACT, ANSWER);
            if (!ok) {
                ok = reply(socket, LocalSocketAddress.Namespace.FILESYSTEM, ANSWER);
            }
            if (!ok) {
                // 有些版本 socket 名带前缀，两种都试不出来就记下来
                Log.e(TAG, "回应失败：socket=" + socket);
            }
        } catch (Throwable t) {
            Log.e(TAG, "onReceive 异常", t);
        }
    }

    /** 连上去写一句话 */
    public static boolean reply(String name, LocalSocketAddress.Namespace ns, String answer) {
        if (name == null || name.length() == 0) {
            return false;
        }
        LocalSocket socket = new LocalSocket();
        try {
            socket.connect(new LocalSocketAddress(name, ns));
            OutputStream out = socket.getOutputStream();
            out.write(answer.getBytes("UTF-8"));
            out.flush();
            Log.i(TAG, "已回应 " + answer + "（" + ns + " 到 " + name + "）");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "回应失败（" + ns + " → " + name + "）：" + t);
            return false;
        } finally {
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
