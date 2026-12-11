package com.jdread.elderhome;

/**
 * WiFi 小工具（P6）。
 *
 * 系统给的 SSID 有三种脏形态：带英文引号（"\u4e2d\u6587SSID"）、未命名网络（&lt;unknown ssid&gt;）、
 * 十六进制形式（0x…）。这段清洗以前在 HomeActivity 与 WifiPage 里各抄了一份（审计 R5），现在只留这里。
 */
final class WifiUtil {

    private WifiUtil() {
    }

    /** 清洗 SSID：去掉引号、过滤未知/十六进制形式；拿不到就返回空串 */
    static String cleanSsid(String ssid) {
        if (ssid == null) {
            return "";
        }
        String s = ssid.trim();
        if (s.length() > 1 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1);
        }
        if (s.length() == 0 || "<unknown ssid>".equals(s) || s.startsWith("0x")) {
            return "";
        }
        return s;
    }
}
