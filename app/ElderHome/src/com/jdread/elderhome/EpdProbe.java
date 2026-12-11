package com.jdread.elderhome;

/**
 * EpdProbe —— EPD 通道「试探」代码（WP-C，配合 分析-阶段76 的改造）。
 *
 * 这台 JDRead 的 framework 是 Onyx 定制版，framework.jar 里有
 *   · android.onyx.ViewUpdateHelper    —— applyGCOnce() / fullRefreshScreen(View) / repaintEverything() /
 *                                          refreshScreen(View,int) / toggleA2Mode()
 *   · android.onyx.util.PhoneWindowHelper —— 实例方法 fullRefreshScreen()（其实是发 "refresh_screen" 广播给系统自己）
 *   · android.onyx.hardware.DeviceConfig  —— sharedInstance(Context).enableA2Scrolling()
 *   · android.onyx.BroadcastHelper        —— "action.toggle.a2.mode" 等广播（框架内部用，无 extra）
 * 这些都**不在公开 SDK 里**，只能反射。本类的全部意义就是：把这些通道变成「可探测、可记录、可开关」的，
 * 方便改造阶段的真机调试；确认可用后再考虑固化成正式路径。
 *
 * ★ 定位声明：这是「试探」代码，任何一项失败都必须能退化到原实现（RefreshController 的铺黑重绘）。
 *   因此：
 *     1) 每个反射调用都单独 try/catch(Throwable)，绝不把异常抛给调用方；
 *     2) 任何方法在任何失败路径上都返回「安全默认值」（false / "?" / 5），不崩、不空指针；
 *     3) **不要在默认路径里依赖它** —— 调用方（RefreshController）必须把返回值 false 当作
 *        「本机没有这条通道」并继续走老的铺黑兜底；
 *     4) probe() 只做「探测 + 记录」，**不主动调用**任何刷屏方法（避免探测本身产生副作用）；
 *        真正的「调用是否成功」证据由 fullRefresh()/toggleA2() 每次执行后写进 lastResult 并 Log 出来。
 *
 * Java 6/7 语法；为免加 import，全部用全限定名。
 */
final class EpdProbe {

    private static final String TAG = "DSHPERF";
    private static final String KEY_AUTO_REFRESH = "auto_refresh_press_times";
    private static final int GC_DEFAULT = 5;

    private static final String CLS_VUH = "android.onyx.ViewUpdateHelper";
    private static final String CLS_PWH = "android.onyx.util.PhoneWindowHelper";
    private static final String CLS_DC  = "android.onyx.hardware.DeviceConfig";
    private static final String CLS_BH  = "android.onyx.BroadcastHelper";
    private static final String CLS_EIH = "android.onyx.optimization.EInkHelper";

    /** 应用级 Context 缓存：toggleA2/a2State/gcInterval 都没有 Context 参数，只能靠它（或 ActivityThread 反射）拿到 */
    private static android.content.Context ctx;

    private static String cachedProbe;     // probe() 结果缓存
    private static boolean dumped;         // dumpToLog() 只打一次
    private static String lastResult = "未调用";  // 最近一次 fullRefresh/toggleA2 的选取与结果

    private EpdProbe() {
    }

    // ------------------------------------------------------------------ 对外接口

    /**
     * 探测本机可用的 EPD 通道，返回一行人类可读结果（结果缓存，第二次直接返回）。
     * 只报告「类/方法是否存在 + 当前设置值 + 最近一次调用结果」，不调用任何刷屏方法。
     */
    static String probe() {
        if (cachedProbe != null) {
            return cachedProbe;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("EPD探测[");
        sb.append("VUH=").append(clsExists(CLS_VUH));
        sb.append(" PWH=").append(clsExists(CLS_PWH));
        sb.append(" DC=").append(clsExists(CLS_DC));
        sb.append(" BH=").append(clsExists(CLS_BH));
        sb.append(" EIH=").append(clsExists(CLS_EIH));
        sb.append("]");
        sb.append(" VUH方法{").append(methodsOf(CLS_VUH, new String[] {
                "applyGCOnce", "fullRefreshScreen", "repaintEverything",
                "refreshScreen", "toggleA2Mode", "inSystemFastMode" })).append("}");
        sb.append(" PWH方法{").append(methodsOf(CLS_PWH, new String[] {
                "fullRefreshScreen", "toggleA2" })).append("}");
        sb.append(" a2=").append(a2State());
        sb.append(" gc=").append(gcInterval());
        sb.append(" last=").append(lastResult);
        cachedProbe = sb.toString();
        return cachedProbe;
    }

    /** 把 probe() 结果完整打进 Log.d(DSHPERF)，只打一次；首次还会把 VUH/PWH 的全部方法名列出来（给下一位接手的人看证据）。 */
    static void dumpToLog() {
        if (dumped) {
            return;
        }
        dumped = true;
        try {
            android.util.Log.d(TAG, probe());
            android.util.Log.d(TAG, "VUH全部方法: " + allMethods(CLS_VUH));
            android.util.Log.d(TAG, "PWH全部方法: " + allMethods(CLS_PWH));
            android.util.Log.d(TAG, "VUH静态字段: " + staticFields(CLS_VUH));
        } catch (Throwable t) {
            // 日志打不出去也不影响任何功能
        }
    }

    /**
     * 全刷：按优先级逐条尝试 Onyx 通道，返回是否成功（成功即「已发出一次整屏 GC/刷新」）。
     * 全部失败返回 false —— 调用方据此退化到铺黑方案。
     */
    static boolean fullRefresh(android.app.Activity act) {
        if (act == null) {
            return false;
        }
        // 顺手缓存 Context，供 toggleA2/a2State/gcInterval 用
        if (ctx == null) {
            try {
                ctx = act.getApplicationContext();
            } catch (Throwable t) {
                // ignore
            }
        }
        android.view.View decor = null;
        try {
            decor = act.getWindow().getDecorView();
        } catch (Throwable t) {
            // ignore
        }

        // ① ViewUpdateHelper.applyGCOnce()  —— 最直接的「立刻做一次 GC（整屏全刷）」
        if (callStatic(CLS_VUH, "applyGCOnce", new Class[0], new Object[0])) {
            record("VUH.applyGCOnce:OK");
            return true;
        }
        // ② ViewUpdateHelper.fullRefreshScreen(View) —— 对整屏按 mode=98(GC) 发一次 REFRESH_SCREEN
        if (decor != null && callStatic(CLS_VUH, "fullRefreshScreen",
                new Class[] { android.view.View.class }, new Object[] { decor })) {
            record("VUH.fullRefreshScreen(View):OK");
            return true;
        }
        // ③ ViewUpdateHelper.repaintEverything() / (int)
        if (callStatic(CLS_VUH, "repaintEverything", new Class[0], new Object[0])) {
            record("VUH.repaintEverything():OK");
            return true;
        }
        if (callStatic(CLS_VUH, "repaintEverything", new Class[] { int.class },
                new Object[] { new Integer(98) })) {
            record("VUH.repaintEverything(98):OK");
            return true;
        }
        // ④ ViewUpdateHelper.refreshScreen(View, int) —— mode 98 = UI_GC_MODE
        if (decor != null && callStatic(CLS_VUH, "refreshScreen",
                new Class[] { android.view.View.class, int.class },
                new Object[] { decor, new Integer(98) })) {
            record("VUH.refreshScreen(View,98):OK");
            return true;
        }
        // ⑤ PhoneWindowHelper 实例方法 fullRefreshScreen()（(View)/(Activity)/无参 都试）—— 只发广播，优先级最低
        Object pwh = pwhInstance(act);
        if (pwh != null) {
            if (callInstance(pwh, "fullRefreshScreen", new Class[0], new Object[0])) {
                record("PWH.fullRefreshScreen():OK");
                return true;
            }
            if (decor != null && callInstance(pwh, "fullRefreshScreen",
                    new Class[] { android.view.View.class }, new Object[] { decor })) {
                record("PWH.fullRefreshScreen(View):OK");
                return true;
            }
            if (callInstance(pwh, "fullRefreshScreen",
                    new Class[] { android.app.Activity.class }, new Object[] { act })) {
                record("PWH.fullRefreshScreen(Activity):OK");
                return true;
            }
        }
        record("EPD通道全失败:切铺黑兜底");
        return false;
    }

    /**
     * A2 快刷切换（广播）：发 "action.toggle.a2.mode"，先带 extra("state") 再补一次不带 extra
     * （框架原版 BroadcastHelper 就是不带 extra 发的，两种都发以覆盖不同固件）。返回是否至少发出一次。
     * ★ 只发广播，不改任何系统设置。
     */
    static boolean toggleA2(boolean on) {
        android.content.Context c = context();
        if (c == null) {
            record("toggleA2:无Context");
            return false;
        }
        boolean sent = false;
        try {
            android.content.Intent i = new android.content.Intent("action.toggle.a2.mode");
            i.putExtra("state", on);
            c.sendBroadcast(i);
            sent = true;
        } catch (Throwable t) {
            // ignore
        }
        try {
            c.sendBroadcast(new android.content.Intent("action.toggle.a2.mode"));
            sent = true;
        } catch (Throwable t) {
            // ignore
        }
        record("toggleA2(" + on + ")=" + sent);
        return sent;
    }

    /**
     * 读 A2 当前状态：先试反射 DeviceConfig.sharedInstance(ctx).enableA2Scrolling()，
     * 再试 Settings.Global/System 的 "ENABLE_A2_SCROLLING"/"enable_a2_scrolling"（隐藏键名直传字符串）。
     * 读不到返回 "?"，绝不崩。
     */
    static String a2State() {
        // ① onyx.json 里 enable_a2_scrolling 的真值（DeviceConfig 读的）
        try {
            android.content.Context c = context();
            if (c != null) {
                Class dc = Class.forName(CLS_DC);
                java.lang.reflect.Method si = dc.getMethod("sharedInstance",
                        new Class[] { android.content.Context.class });
                Object inst = si.invoke(null, new Object[] { c });
                if (inst != null) {
                    java.lang.reflect.Method m = dc.getMethod("enableA2Scrolling", new Class[0]);
                    Object r = m.invoke(inst, new Object[0]);
                    if (r instanceof java.lang.Boolean) {
                        return "DeviceConfig.enableA2Scrolling=" + r;
                    }
                }
            }
        } catch (Throwable t) {
            // ignore, 继续试 Settings
        }
        // ② Settings.Global / Settings.System 里万一有人塞了同名键（先字符串后 int）
        String[] keys = new String[] { "ENABLE_A2_SCROLLING", "enable_a2_scrolling" };
        android.content.Context c = context();
        if (c != null) {
            for (int i = 0; i < keys.length; i++) {
                try {
                    String v = android.provider.Settings.Global.getString(c.getContentResolver(), keys[i]);
                    if (v != null) {
                        return "Global." + keys[i] + "=" + v;
                    }
                } catch (Throwable t) {
                    // ignore
                }
                try {
                    String v = android.provider.Settings.System.getString(c.getContentResolver(), keys[i]);
                    if (v != null) {
                        return "System." + keys[i] + "=" + v;
                    }
                } catch (Throwable t) {
                    // ignore
                }
            }
        }
        return "?";
    }

    /**
     * 读系统「每 N 次屏幕更新自动全刷一次」（Settings.System.auto_refresh_press_times），
     * 读不到返回默认 5。
     */
    static int gcInterval() {
        try {
            android.content.Context c = context();
            if (c == null) {
                return GC_DEFAULT;
            }
            return android.provider.Settings.System.getInt(c.getContentResolver(), KEY_AUTO_REFRESH, GC_DEFAULT);
        } catch (Throwable t) {
            return GC_DEFAULT;
        }
    }

    /** 写 auto_refresh_press_times，成功返回 true；无 Context/无权限/异常一律 false。 */
    static boolean setGcInterval(int n) {
        try {
            android.content.Context c = context();
            if (c == null) {
                return false;
            }
            return android.provider.Settings.System.putInt(c.getContentResolver(), KEY_AUTO_REFRESH, n);
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ 内部实现

    private static void record(String s) {
        lastResult = s;
        cachedProbe = null;   // 让下一次 probe() 带上最新结果
        try {
            android.util.Log.d(TAG, "EPD " + s);
        } catch (Throwable t) {
            // ignore
        }
    }

    /** 不触发类初始化的存在性检查（避免静态初始化异常）。 */
    private static boolean clsExists(String name) {
        try {
            Class.forName(name, false, EpdProbe.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 调用静态方法；找不到方法或调用抛异常都返回 false。 */
    private static boolean callStatic(String cls, String name, Class[] sig, Object[] args) {
        try {
            Class c = Class.forName(cls);
            java.lang.reflect.Method m = findMethod(c, name, sig);
            if (m == null) {
                return false;
            }
            m.setAccessible(true);
            m.invoke(null, args);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 调用实例方法；找不到方法或调用抛异常都返回 false。 */
    private static boolean callInstance(Object target, String name, Class[] sig, Object[] args) {
        if (target == null) {
            return false;
        }
        try {
            java.lang.reflect.Method m = target.getClass().getMethod(name, sig);
            m.setAccessible(true);
            m.invoke(target, args);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 先按 getMethod（public，含继承），失败再按 getDeclaredMethod（含私有）。 */
    private static java.lang.reflect.Method findMethod(Class c, String name, Class[] sig) {
        try {
            return c.getMethod(name, sig);
        } catch (Throwable t) {
            // 落到 declared
        }
        try {
            return c.getDeclaredMethod(name, sig);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 取 PhoneWindowHelper 实例：先反射静态字段 helper，再试 sharedInstance(Context)/getInstance()。
     * 拿不到就返回 null（第 ⑤ 条通道作废，不影响其它通道）。
     */
    private static Object pwhInstance(android.app.Activity act) {
        try {
            Class c = Class.forName(CLS_PWH);
            try {
                java.lang.reflect.Field f = c.getDeclaredField("helper");
                f.setAccessible(true);
                Object o = f.get(null);
                if (o != null) {
                    return o;
                }
            } catch (Throwable t) {
                // ignore
            }
            try {
                java.lang.reflect.Method m = c.getMethod("sharedInstance",
                        new Class[] { android.content.Context.class });
                Object o = m.invoke(null, new Object[] { act });
                if (o != null) {
                    return o;
                }
            } catch (Throwable t) {
                // ignore
            }
            try {
                java.lang.reflect.Method m = c.getMethod("getInstance", new Class[0]);
                Object o = m.invoke(null, new Object[0]);
                if (o != null) {
                    return o;
                }
            } catch (Throwable t) {
                // ignore
            }
        } catch (Throwable t) {
            // ignore
        }
        return null;
    }

    /**
     * 取应用级 Context：优先用 fullRefresh() 缓存的；否则反射 ActivityThread.currentApplication()
     * （没有 Context 也能拿到，不需要改签名）。拿不到返回 null。
     */
    private static android.content.Context context() {
        if (ctx != null) {
            return ctx;
        }
        try {
            Class at = Class.forName("android.app.ActivityThread");
            java.lang.reflect.Method m = at.getMethod("currentApplication", new Class[0]);
            Object o = m.invoke(null, new Object[0]);
            if (o instanceof android.content.Context) {
                ctx = (android.content.Context) o;
            }
        } catch (Throwable t) {
            // ignore
        }
        return ctx;
    }

    /** 列出指定方法名是否存在及其参数个数，例如 "applyGCOnce@0 fullRefreshScreen@1 "。 */
    private static String methodsOf(String cls, String[] names) {
        StringBuilder sb = new StringBuilder();
        try {
            Class c = Class.forName(cls, false, EpdProbe.class.getClassLoader());
            java.lang.reflect.Method[] ms = c.getDeclaredMethods();
            for (int i = 0; i < names.length; i++) {
                int pc = -1;
                for (int j = 0; j < ms.length; j++) {
                    if (ms[j].getName().equals(names[i])) {
                        pc = ms[j].getParameterTypes().length;
                        break;
                    }
                }
                sb.append(names[i]);
                if (pc >= 0) {
                    sb.append('@').append(pc);
                } else {
                    sb.append("=无");
                }
                sb.append(' ');
            }
        } catch (Throwable t) {
            sb.append("类缺失 ");
        }
        return sb.toString();
    }

    /** 全量列出某类的公开+声明方法名（只用于首次 dump 的证据）。 */
    private static String allMethods(String cls) {
        StringBuilder sb = new StringBuilder();
        try {
            Class c = Class.forName(cls, false, EpdProbe.class.getClassLoader());
            java.lang.reflect.Method[] ms = c.getDeclaredMethods();
            for (int i = 0; i < ms.length; i++) {
                sb.append(ms[i].getName()).append('/').append(ms[i].getParameterTypes().length).append(' ');
            }
        } catch (Throwable t) {
            sb.append("类缺失");
        }
        return sb.toString();
    }

    /** 列出某类的静态字段名（找 helper 之类的单例入口用）。 */
    private static String staticFields(String cls) {
        StringBuilder sb = new StringBuilder();
        try {
            Class c = Class.forName(cls, false, EpdProbe.class.getClassLoader());
            java.lang.reflect.Field[] fs = c.getDeclaredFields();
            for (int i = 0; i < fs.length; i++) {
                if (java.lang.reflect.Modifier.isStatic(fs[i].getModifiers())) {
                    sb.append(fs[i].getName()).append(' ');
                }
            }
        } catch (Throwable t) {
            sb.append("类缺失");
        }
        return sb.toString();
    }
}
