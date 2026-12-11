package com.kingroot.kinguser;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.util.Log;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * 直接探测 KingRoot 守护进程的抽象 socket（P17 侦察用）。
 *
 * 背景：`krfcommd`（root 进程）还在监听
 *   @com.kingroot.kinguser.su.379
 *   @com.kingroot.kinguser.policy.monitor.379
 * 抽象 socket 不做权限检查（只看 SELinux），所以普通 App 也能连上去说话。
 * 这里先"听"服务端有没有主动打招呼，再发几个探针字符串，把回应全打进 logcat。
 */
public final class KrProbe {

    static final String TAG = "DSHKU";

    private KrProbe() {
    }

    public static void runAll() {
        probe("com.kingroot.kinguser.su.379");
        probe("com.kingroot.kinguser.policy.monitor.379");
        probe("com.kingroot.kinguser.ku_server");
    }

    private static void probe(String name) {
        LocalSocket socket = new LocalSocket();
        try {
            socket.connect(new LocalSocketAddress(name, LocalSocketAddress.Namespace.ABSTRACT));
            Log.i(TAG, "已连上 @" + name);
            try {
                socket.setSoTimeout(1500);
            } catch (Throwable ignored) {
            }
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            // 1) 先听：守护进程可能主动发一句问候/协议版本
            byte[] buf = new byte[256];
            try {
                int n = in.read(buf);
                if (n > 0) {
                    Log.i(TAG, "@" + name + " 主动发来 " + n + " 字节: " + hex(buf, n));
                } else {
                    Log.i(TAG, "@" + name + " 无问候（read=" + n + "）");
                }
            } catch (Throwable t) {
                Log.i(TAG, "@" + name + " 无问候: " + t);
            }

            // 2) 再发探针：先试 su 那条链里出现过的关键字
            String[] probes = new String[] { "ALLOW", "SUPER_ALLOW", "id\n", "version_high\n" };
            for (int i = 0; i < probes.length; i++) {
                try {
                    out.write(probes[i].getBytes("UTF-8"));
                    out.flush();
                    Log.i(TAG, "@" + name + " 已发 " + probes[i].replace("\n", "\\n"));
                    try {
                        int n = in.read(buf);
                        Log.i(TAG, "@" + name + " 回应(" + probes[i] + ") = " + (n > 0 ? hex(buf, n) : ("read=" + n)));
                    } catch (Throwable t) {
                        Log.i(TAG, "@" + name + " 无回应(" + probes[i] + "): " + t);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "@" + name + " 发送失败: " + t);
                    break;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "连不上 @" + name + "：" + t);
        } finally {
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String hex(byte[] b, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            int v = b[i] & 0xFF;
            if (v >= 32 && v < 127) {
                sb.append((char) v);
            } else {
                sb.append('.').append(String.format("%02X", v));
            }
        }
        return sb.toString();
    }
}
