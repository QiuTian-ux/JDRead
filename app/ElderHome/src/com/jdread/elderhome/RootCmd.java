package com.jdread.elderhome;

import java.io.File;
import java.io.FileOutputStream;

/**
 * 与 root 助手（/system/etc/gdosd.sh）通信：写一行命令到 /sdcard/.gdos/open.cmd，
 * 助手读走后执行并删除该文件。
 * 命令格式：settings: ｜ wifi: ｜ home:
 *
 * P7：**不再有 openBook（open:<路径>）**——以前它会把书交给京东阅读打开；
 * 现在 TXT/EPUB/CBZ 都由自研阅读器读，其它格式直接告诉用户"暂时打不开"。
 */
final class RootCmd {

    private static final String DIR = "/sdcard/.gdos";
    private static final String CMD = DIR + "/open.cmd";

    private RootCmd() {
    }

    static boolean available() {
        File d = new File(DIR);
        return d.exists() && d.canWrite();
    }

    static boolean send(String command) {
        FileOutputStream fos = null;
        try {
            File dir = new File(DIR);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            fos = new FileOutputStream(CMD);
            fos.write(command.getBytes("UTF-8"));
            fos.flush();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Exception e) {
                    // ignore
                }
            }
        }
    }

    static boolean settings() {
        return send("settings:");
    }

    static boolean wifi() {
        return send("wifi:");
    }
}
