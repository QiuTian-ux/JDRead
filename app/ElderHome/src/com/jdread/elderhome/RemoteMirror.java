package com.jdread.elderhome;

/**
 * P80：远程镜像 —— 把当前界面渲成一张小 JPEG 推给 PC（USB 遥控器"秒响应"的关键）
 *
 * 为什么要它：`screencap` 在这台 i.MX6 上一帧要 2.2~4.6 秒
 * （实测：读帧缓冲 1015ms + PNG 编码约 1400ms + 传输 400ms），
 * 用"反复截图"做遥控，怎么优化都比不上本地键盘 —— 用户原话"带 USB 结果还没蓝牙键盘快"。
 *
 * 改成：**让 App 自己渲**。界面变化时（不用轮询）延迟 200ms 把整屏画进一张
 * 480 宽的小位图，后台线程压成 JPEG（约 30~60KB）原子落盘，PC 侧只做
 * "读 remote.info 看序号变没变 → 变了就拉 remote.jpg"。整条链路从 2~4.6 秒压到 0.5 秒内。
 *
 * 输出：
 *   /sdcard/.gdos/remote.jpg    当前界面缩略图（先写 .tmp 再 rename，PC 不会读到半个文件）
 *   /sdcard/.gdos/remote.info   一行 "序号 字节数"，PC 用它判断有没有更新
 *                               （序号只在"变了"时才动，PC 不必去比对图像内容）
 *
 * 开关：/sdcard/.gdos/settings.json 里的 `remote_mirror`（默认 1）。
 *       设成 0 → 完全不挂钩子，一点开销都没有（等同这个类不存在）。
 * **P80 补丁（重要）：现在还要"PC 在不在"这一条件** —— PC 侧每 3 秒写一次
 *       /sdcard/.gdos/remote.ping（心跳）；只有心跳文件新鲜（<6 秒）时才推图。
 *       所以：**遥控器没开 = 设备零开销**（不用再去改 settings.json 做取舍）。
 * 代价：PC 连着时，每次界面重绘后多一次渲染（约 50~150ms CPU）+ 一次 JPEG 压缩。
 * 安全：整条链路任何异常都吞掉并放弃本次镜像 —— 绝不允许影响阅读。
 */
final class RemoteMirror {

    static final String IMG = "/sdcard/.gdos/remote.jpg";
    private static final String TMP = IMG + ".tmp";
    private static final String INFO = "/sdcard/.gdos/remote.info";
    private static final String INFO_TMP = INFO + ".tmp";
    private static final String PING = "/sdcard/.gdos/remote.ping";
    private static final long PING_TTL = 6000L;  // 心跳超过这么久没更新 → 认为 PC 不在
    private static final long PING_CHECK_MS = 1000L; // 心跳文件最多每秒 stat 一次（别每帧都碰文件系统）

    private static final int OUT_W = 400;        // 输出宽度（高度按屏幕比例）
    private static final int QUALITY = 50;       // JPEG 质量（白底黑字，够看就行）
    private static final long DEBOUNCE = 80L;    // 界面连续变化时只推最后一次（实测 200ms 偏保守）

    private static final android.os.Handler UI =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private static Runnable pending;
    private static android.app.Activity lastAct;
    private static int seq = 0;                  // 序号（进程内递增；重启后从 1 重来，PC 只比"变没变"）
    private static volatile boolean busy = false;
    private static volatile boolean dirty = false;

    private RemoteMirror() {
    }

    static boolean enabled() {
        try {
            if (!AppSettings.getBool("remote_mirror", true)) {
                return false;
            }
            return pcConnected();
        } catch (Throwable t) {
            return false;
        }
    }

    /** PC 在不在：看心跳文件新不新鲜（最多每秒 stat 一次） */
    private static boolean pcConnected() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - pingCheckedAt < PING_CHECK_MS) {
            return pingOk;
        }
        pingCheckedAt = now;
        try {
            long t = new java.io.File(PING).lastModified();
            pingOk = t > 0L && (System.currentTimeMillis() - t) < PING_TTL;
        } catch (Throwable t) {
            pingOk = false;
        }
        return pingOk;
    }

    private static long pingCheckedAt = 0L;
    private static boolean pingOk = false;

    /** 在 Activity.onCreate 里调一次即可（内部会延后到视图树就绪再挂钩子）
     *  注意：**这里绝不能因为"当前没有心跳"就提前 return** —— App 是先启动的，
     *  遥控器后连；提前 return 会导致钩子永远挂不上（P80 踩过这个坑，实测验证 B 失败）。 */
    static void attach(final android.app.Activity act) {
        if (act == null) {
            return;
        }
        lastAct = act;
        try {
            act.getWindow().getDecorView().post(new Runnable() {
                public void run() {
                    try {
                        android.view.View decor = act.getWindow().getDecorView();
                        decor.getViewTreeObserver().addOnPreDrawListener(
                                new android.view.ViewTreeObserver.OnPreDrawListener() {
                                    public boolean onPreDraw() {
                                        schedule();
                                        return true;      // 绝不拦绘制
                                    }
                                });
                        schedule();               // 先推一帧，PC 一连上就有画面
                    } catch (Throwable t) {
                        // ignore
                    }
                }
            });
        } catch (Throwable t) {
            // ignore
        }
    }

    /** 界面要重绘了 → 防抖后推一帧 */
    private static void schedule() {
        if (!enabled() || lastAct == null) {
            return;
        }
        if (busy) {
            dirty = true;                         // 正在压上一帧：记一笔，压完再补
            return;
        }
        if (pending != null) {
            UI.removeCallbacks(pending);
        }
        pending = new Runnable() {
            public void run() {
                pending = null;
                dump();
            }
        };
        UI.postDelayed(pending, DEBOUNCE);
    }

    /** UI 线程：把 decorView 按比例画进小位图（含所有覆盖层） */
    private static void dump() {
        android.app.Activity act = lastAct;
        if (act == null || busy || act.isFinishing()) {
            return;
        }
        android.graphics.Bitmap small = null;
        try {
            android.view.View decor = act.getWindow().getDecorView();
            int w = decor.getWidth();
            int h = decor.getHeight();
            if (w < 16 || h < 16) {
                return;
            }
            int ow = OUT_W;
            int oh = Math.max(1, (int) ((long) h * OUT_W / w));
            small = android.graphics.Bitmap.createBitmap(ow, oh,
                    android.graphics.Bitmap.Config.RGB_565);
            android.graphics.Canvas c = new android.graphics.Canvas(small);
            c.drawColor(android.graphics.Color.WHITE);
            float s = (float) ow / (float) w;
            c.scale(s, s);
            decor.draw(c);
        } catch (Throwable t) {
            if (small != null) {
                small.recycle();
            }
            return;                                // 镜像失败就放弃这一次，绝不影响界面
        }
        busy = true;
        final android.graphics.Bitmap bmp = small;
        new Thread(new Runnable() {
            public void run() {
                java.io.FileOutputStream fos = null;
                try {
                    java.io.File f = new java.io.File(IMG);
                    if (f.getParentFile() != null) {
                        f.getParentFile().mkdirs();
                    }
                    fos = new java.io.FileOutputStream(TMP, false);
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, QUALITY, fos);
                    fos.flush();
                    fos.close();
                    fos = null;
                    new java.io.File(TMP).renameTo(new java.io.File(IMG));
                    int n = ++seq;
                    long size = new java.io.File(IMG).length();
                    writeInfo(n, size);
                } catch (Throwable t) {
                    // ignore
                } finally {
                    if (fos != null) {
                        try {
                            fos.close();
                        } catch (Throwable t) {
                        }
                    }
                    bmp.recycle();
                    busy = false;
                    if (dirty) {                   // 压这帧期间界面又变了 → 补一帧
                        dirty = false;
                        UI.post(new Runnable() {
                            public void run() {
                                schedule();
                            }
                        });
                    }
                }
            }
        }).start();
    }

    private static void writeInfo(int n, long size) {
        java.io.FileOutputStream fos = null;
        try {
            fos = new java.io.FileOutputStream(INFO_TMP, false);
            fos.write((n + " " + size + "\n").getBytes("UTF-8"));
            fos.flush();
            fos.close();
            fos = null;
            new java.io.File(INFO_TMP).renameTo(new java.io.File(INFO));
        } catch (Throwable t) {
            // ignore
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Throwable t) {
                }
            }
        }
    }
}
