package com.jdread.elderhome;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.Iterator;

/**
 * P4：全系统设置的唯一存储 —— /sdcard/.gdos/settings.json
 *
 * 为什么收敛：以前分散在
 *   · /sdcard/.gdos/config               key=value（refresh_every / font_size / light / toast_ms 等）
 *   · /sdcard/.gdos/reader_config.json   global 段（字号/行距/边距/段间距/字体/对比度/方向…）
 * 两个文件里，改一处要记得同步另一处（refresh_every 与 refreshEvery 就长期双写）。
 * 现在只有这一个文件：字符串值 + 类型化读写，内存缓存（老 Config 取一个键就要读一次文件）。
 *
 * 一次性迁移：文件不存在时，把上面两个老文件的内容读进来写成 settings.json；
 * 老文件一个都不删（可回退），迁移来源记在 "migratedFrom" 字段里。
 */
final class AppSettings {

    static final String FILE = "/sdcard/.gdos/settings.json";
    static final String LEGACY_CONFIG = "/sdcard/.gdos/config";
    static final String LEGACY_READER = "/sdcard/.gdos/reader_config.json";
    static final int VERSION = 2;

    private static JSONObject values;      // 内存缓存
    private static boolean migrated = false;

    private AppSettings() {
    }

    /** 首次使用时把老文件迁移过来；之后每次 get/put 都走内存缓存 */
    static synchronized void ensureMigrated() {
        if (migrated) {
            return;
        }
        migrated = true;
        load();
        if (values.length() > 0) {
            return;                        // 新文件已经有内容（或刚写过），不用迁移
        }
        JSONObject legacy = readLegacy();
        if (legacy.length() == 0) {
            return;                        // 全新安装：什么都不写，等第一次 put 时再落盘
        }
        values = legacy;
        values.remove("version");
        write();
    }

    static synchronized String get(String key, String def) {
        ensureMigrated();
        String v = values.optString(key, null);
        return (v == null || v.length() == 0) ? def : v;
    }

    static synchronized int getInt(String key, int def) {
        try {
            return Integer.parseInt(get(key, String.valueOf(def)));
        } catch (Throwable t) {
            return def;
        }
    }

    static synchronized float getFloat(String key, float def) {
        try {
            return Float.parseFloat(get(key, String.valueOf(def)));
        } catch (Throwable t) {
            return def;
        }
    }

    static synchronized boolean getBool(String key, boolean def) {
        String v = get(key, def ? "1" : "0");
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    static synchronized boolean has(String key) {
        ensureMigrated();
        return values.has(key) && values.optString(key, "").length() > 0;
    }

    static synchronized boolean put(String key, String value) {
        ensureMigrated();
        try {
            values.put(key, value == null ? "" : value);
            return write();
        } catch (Throwable t) {
            return false;
        }
    }

    static synchronized void putInt(String key, int value) {
        put(key, String.valueOf(value));
    }

    static synchronized void putFloat(String key, float value) {
        put(key, String.valueOf(value));
    }

    static synchronized void putBool(String key, boolean value) {
        put(key, value ? "1" : "0");
    }

    /** 删掉一个键（迁移/收敛时清理老键名用） */
    static synchronized boolean remove(String key) {
        ensureMigrated();
        try {
            values.remove(key);
            return write();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 恢复默认：只留版本号与迁移标记 */
    static synchronized void reset() {
        ensureMigrated();
        JSONObject keep = new JSONObject();
        try {
            keep.put("version", VERSION);
            if (values.has("migratedFrom")) {
                keep.put("migratedFrom", values.opt("migratedFrom"));
            }
        } catch (Throwable t) {
            // ignore
        }
        values = keep;
        write();
    }

    // ---------------- 内部 ----------------

    private static void load() {
        if (values != null) {
            return;
        }
        values = new JSONObject();
        JSONObject o = readJson(FILE);
        if (o != null) {
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                try {
                    values.put(k, String.valueOf(o.opt(k)));
                } catch (Throwable t) {
                    // ignore
                }
            }
        }
    }

    private static boolean write() {
        try {
            JSONObject out = new JSONObject();
            Iterator<String> it = values.keys();
            while (it.hasNext()) {
                String k = it.next();
                out.put(k, values.optString(k, ""));
            }
            out.put("version", VERSION);
            if (!out.has("migratedFrom") && migratedFrom != null) {
                out.put("migratedFrom", migratedFrom);
            }
            File f = new File(FILE);
            if (f.getParentFile() != null) {
                f.getParentFile().mkdirs();
            }
            FileOutputStream fos = new FileOutputStream(f, false);
            fos.write(out.toString(1).replace("\\/", "/").getBytes("UTF-8"));
            fos.flush();
            fos.close();
            values = out;                  // 保持内存与磁盘一致（含 version/迁移标记）
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String migratedFrom;

    /** 读老的两个文件，合成一份设置 */
    private static JSONObject readLegacy() {
        JSONObject out = new JSONObject();
        boolean any = false;

        // ① /sdcard/.gdos/config（key=value）
        BufferedReader br = null;
        try {
            File f = new File(LEGACY_CONFIG);
            if (f.exists()) {
                br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                String line;
                while ((line = br.readLine()) != null) {
                    int i = line.indexOf('=');
                    if (i > 0) {
                        out.put(line.substring(0, i).trim(), line.substring(i + 1).trim());
                        any = true;
                    }
                }
            }
        } catch (Throwable t) {
            // 老文件坏了就当没有
        } finally {
            close(br);
        }

        // ② reader_config.json 的 global 段（设置）
        try {
            JSONObject legacyReader = readJson(LEGACY_READER);
            if (legacyReader != null) {
                JSONObject g = legacyReader.optJSONObject("global");
                if (g != null) {
                    Iterator<String> it = g.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        if ("offset".equals(k)) {
                            continue;              // offset 属于「每本书」，归 library.json
                        }
                        out.put(k, String.valueOf(g.opt(k)));
                        any = true;
                    }
                }
            }
        } catch (Throwable t) {
            // 老文件坏了就当没有
        }

        if (!any) {
            return new JSONObject();
        }
        try {
            out.put("version", VERSION);
            out.put("migratedAt", System.currentTimeMillis());
            org.json.JSONArray from = new org.json.JSONArray();
            if (new File(LEGACY_CONFIG).exists()) {
                from.put("config");
            }
            if (new File(LEGACY_READER).exists()) {
                from.put("reader_config.json/global");
            }
            out.put("migratedFrom", from);
            migratedFrom = from.toString();
        } catch (Throwable t) {
            // ignore
        }
        return out;
    }

    private static JSONObject readJson(String path) {
        BufferedReader br = null;
        try {
            File f = new File(path);
            if (!f.exists()) {
                return null;
            }
            br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            String s = sb.toString().trim();
            if (s.length() == 0) {
                return null;
            }
            return new JSONObject(s);
        } catch (Throwable t) {
            return null;
        } finally {
            close(br);
        }
    }

    private static void close(BufferedReader br) {
        if (br != null) {
            try {
                br.close();
            } catch (Throwable t) {
                // ignore
            }
        }
    }
}
