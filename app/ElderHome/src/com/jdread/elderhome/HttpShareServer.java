package com.jdread.elderhome;

import android.graphics.BitmapFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/**
 * 极简「网络传书」服务：在设备上开一个 HTTP 服务，
 * 电脑浏览器打开 http://<设备IP>:8080 选文件上传，书落到 /sdcard/Books。
 * 纯 java.net 实现，不依赖第三方库。
 */
final class HttpShareServer {

    interface Log {
        void onLine(String line);
    }

    /** P83：遥控按键入口（实现方负责切 UI 线程并注入前台页面） */
    interface Keys {
        void press(int code);
    }

    private static final int PORT = 8080;
    private static final int MAX_BODY = 200 * 1024 * 1024;
    private static final byte[] CRLFCRLF = new byte[] { 13, 10, 13, 10 };

    private final File dir;
    private final Log log;
    private Keys keys;

    /** P83：注册按键注入器（HomeActivity 启动时调一次） */
    void setKeys(Keys k) {
        keys = k;
    }

    private ServerSocket server;
    private volatile boolean running;
    private Thread thread;

    HttpShareServer(File dir, Log log) {
        this.dir = dir;
        this.log = log;
    }

    boolean isRunning() {
        return running;
    }

    int getPort() {
        return PORT;
    }


    synchronized void start() throws IOException {
        if (running) {
            return;
        }
        if (!dir.exists() && !dir.mkdirs()) {
            log.onLine("目录创建失败: " + dir);
        }
        server = new ServerSocket(PORT);
        running = true;
        thread = new Thread(new Runnable() {
            public void run() {
                loop();
            }
        });
        thread.setDaemon(true);
        thread.start();
        log.onLine("传书服务已开启, 目录=" + dir + " 可写=" + dir.canWrite());
    }

    synchronized void stop() {
        running = false;
        try {
            if (server != null) {
                server.close();
            }
        } catch (IOException e) {
            // ignore
        }
        server = null;
        log.onLine("传书服务已关闭");
    }

    private void loop() {
        while (running) {
            Socket s = null;
            try {
                s = server.accept();
                handle(s);
            } catch (IOException e) {
                if (running) {
                    log.onLine("accept 失败: " + e);
                }
            } catch (Throwable t) {
                log.onLine("处理失败: " + t);
            } finally {
                if (s != null) {
                    try {
                        s.close();
                    } catch (IOException e) {
                        // ignore
                    }
                }
            }
        }
    }

    private void handle(Socket s) throws IOException {
        s.setSoTimeout(30000);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();

        String requestLine = readLine(in);
        if (requestLine == null) {
            return;
        }
        String[] parts = requestLine.split(" ");
        String method = parts.length > 0 ? parts[0] : "";
        String path = parts.length > 1 ? parts[1] : "/";

        int contentLength = -1;
        String contentType = "";
        String line;
        while ((line = readLine(in)) != null && line.length() > 0) {
            int c = line.indexOf(':');
            if (c > 0) {
                String name = line.substring(0, c).trim().toLowerCase();
                String value = line.substring(c + 1).trim();
                if ("content-length".equals(name)) {
                    try {
                        contentLength = Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        contentLength = -1;
                    }
                } else if ("content-type".equals(name)) {
                    contentType = value;
                }
            }
        }

        // P83：HTTP 遥控 —— /remote 遥控页（手机浏览器 / 蓝牙翻页器中转用）+ /key 注入按键
        if ("GET".equals(method) && (path.startsWith("/remote") || path.startsWith("/key"))) {
            if (path.startsWith("/key")) {
                String k = query(path, "k");
                int code = keyCodeOf(k);
                if (code == 0 || keys == null) {
                    send(out, 400, "Bad Request", "未知按键或遥控未就绪: " + k);
                } else {
                    keys.press(code);
                    send(out, 200, "OK", "ok " + k);
                }
            } else {
                send(out, 200, "OK", pageRemote());
            }
            return;
        }
        if ("GET".equals(method)) {
            send(out, 200, "OK", pageUpload());
            return;
        }
        if ("POST".equals(method) && path.startsWith("/upload")) {
            List<String> notes = new ArrayList<String>();
            notes.add("收到 Content-Length=" + contentLength + "，Content-Type=" + contentType);
            if (contentLength > 0 && contentLength <= MAX_BODY) {
                byte[] body = readFully(in, contentLength);
                notes.add("实际读取 " + body.length + " 字节");
                saveParts(body, contentType, notes);
            }
            send(out, 200, "OK", pageResult(notes));
            return;
        }
        if ("POST".equals(method) && path.startsWith("/poster")) {
            // P57：休眠海报上传——只收 1072×1448（屏幕 1:1），存入海报文件夹
            List<String> notes = new ArrayList<String>();
            if (contentLength > 0 && contentLength <= MAX_BODY) {
                byte[] body = readFully(in, contentLength);
                savePosterParts(body, contentType, notes);
            } else {
                notes.add("失败：文件太大（上限 " + MAX_BODY / 1024 / 1024 + "MB）");
            }
            send(out, 200, "OK", pagePosterResult(notes));
            return;
        }
        send(out, 404, "Not Found", "<html><body>404</body></html>");
    }

    // ---------------- HTTP 小工具 ----------------

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == 10) {
                break;
            }
            if (b != 13) {
                buf.write(b);
            }
        }
        if (b == -1 && buf.size() == 0) {
            return null;
        }
        return new String(buf.toByteArray(), "UTF-8");
    }

    private static byte[] readFully(InputStream in, int length) throws IOException {
        byte[] data = new byte[length];
        int read = 0;
        while (read < length) {
            int n = in.read(data, read, length - read);
            if (n < 0) {
                break;
            }
            read += n;
        }
        return data;
    }

    // ---------------- P83：遥控页与按键映射 ----------------

    private static String query(String path, String key) {
        int q = path.indexOf('?');
        if (q < 0) {
            return "";
        }
        String[] ps = path.substring(q + 1).split("&");
        for (int i = 0; i < ps.length; i++) {
            int e = ps[i].indexOf('=');
            if (e > 0 && key.equals(ps[i].substring(0, e))) {
                try {
                    return java.net.URLDecoder.decode(ps[i].substring(e + 1), "UTF-8");
                } catch (Throwable t) {
                    return ps[i].substring(e + 1);
                }
            }
        }
        return "";
    }

    private static int keyCodeOf(String k) {
        if ("up".equals(k)) {
            return android.view.KeyEvent.KEYCODE_DPAD_UP;
        }
        if ("down".equals(k)) {
            return android.view.KeyEvent.KEYCODE_DPAD_DOWN;
        }
        if ("left".equals(k)) {
            return android.view.KeyEvent.KEYCODE_DPAD_LEFT;
        }
        if ("right".equals(k)) {
            return android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
        }
        if ("ok".equals(k)) {
            return android.view.KeyEvent.KEYCODE_DPAD_CENTER;
        }
        if ("back".equals(k)) {
            return android.view.KeyEvent.KEYCODE_BACK;
        }
        return 0;
    }

    /**
     * P83：手机浏览器遥控页。
     * 两种用法：① 手点大按钮；② 蓝牙翻页器连到手机（BLE HID 键盘）后，翻页器按键会以
     * keydown 的形式到达本页（方向键/翻页键/回车），被 JS 捕获后转发给阅读器 —— 这就是
     * 「翻页器 → 手机 → 阅读器」的中转链路，阅读器侧零改动。
     * 注意：音量键浏览器收不到，翻页器要选「方向键/翻页键」模式。
     */
    private static String pageRemote() {
        StringBuilder b = new StringBuilder();
        b.append("<!doctype html><html><head><meta charset='utf-8'>");
        b.append("<meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no'>");
        b.append("<title>JDRead 遥控</title><style>");
        b.append("body{background:#0f1115;color:#e8eaed;font-family:system-ui,sans-serif;margin:0;padding:14px;");
        b.append("-webkit-user-select:none;user-select:none;touch-action:manipulation}");
        b.append("h1{font-size:18px;margin:2px 0 12px}");
        b.append(".grid{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;max-width:430px}");
        b.append("button{padding:30px 0;font-size:24px;border-radius:14px;border:1px solid #2a2f3a;");
        b.append("background:#1a1f29;color:#e8eaed;-webkit-tap-highlight-color:transparent}");
        b.append("button:active{background:#39435c}");
        b.append(".wide{grid-column:span 3}");
        b.append("#st{margin-top:12px;font-size:14px;color:#9fe1cb;min-height:20px}");
        b.append(".tip{font-size:12px;color:#6b7280;margin-top:12px;line-height:1.7}");
        b.append("</style></head><body>");
        b.append("<h1>JDRead 遥控</h1><div class='grid'>");
        b.append("<button data-k='up'>↑</button><button data-k='ok'>OK</button><button data-k='down'>↓</button>");
        b.append("<button data-k='left'>←</button><button class='wide' data-k='back'>返回</button><button data-k='right'>→</button>");
        b.append("</div><div id='st'>就绪</div><div class='tip'>");
        b.append("① 蓝牙翻页器先连到本手机（系统蓝牙），按键模式选「方向键 / 翻页键」——音量键浏览器收不到。<br>");
        b.append("② 本页保持在前台，翻页器按键 = 直接控制阅读器。<br>");
        b.append("③ 前提：手机与阅读器连同一个 WiFi。长按按钮 = 连续执行。</div>");
        b.append("<script>");
        b.append("var st=document.getElementById('st');var last=0;");
        b.append("function press(k){var n=Date.now();if(n-last<110)return;last=n;");
        b.append("fetch('/key?k='+k,{cache:'no-store'}).then(function(r){if(!r.ok)throw 0;");
        b.append("st.textContent='✓ '+k+'  '+new Date().toLocaleTimeString();})");
        b.append(".catch(function(){st.textContent='✗ 发送失败：检查 WiFi / 阅读器是否开着';});}");
        b.append("var map={ArrowUp:'up',ArrowDown:'down',ArrowLeft:'left',ArrowRight:'right',");
        b.append("PageUp:'up',PageDown:'down',Enter:'ok',' ':'ok',Backspace:'back',Escape:'back'};");
        b.append("document.addEventListener('keydown',function(e){var k=map[e.key];");
        b.append("if(k){e.preventDefault();if(!e.repeat)press(k);}},true);");
        b.append("var bs=document.querySelectorAll('button');");
        b.append("for(var i=0;i<bs.length;i++)(function(b){var t=null;");
        b.append("var dn=function(e){e.preventDefault();press(b.getAttribute('data-k'));");
        b.append("t=setInterval(function(){press(b.getAttribute('data-k'));},300);};");
        b.append("var upf=function(){if(t){clearInterval(t);t=null;}};");
        b.append("b.addEventListener('pointerdown',dn);b.addEventListener('pointerup',upf);");
        b.append("b.addEventListener('pointerleave',upf);b.addEventListener('pointercancel',upf);})(bs[i]);");
        b.append("</script></body></html>");
        return b.toString();
    }

    private static void send(OutputStream out, int code, String reason, String html) throws IOException {
        byte[] body = html.getBytes("UTF-8");
        StringBuilder head = new StringBuilder();
        head.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n");
        head.append("Content-Type: text/html; charset=utf-8\r\n");
        head.append("Content-Length: ").append(body.length).append("\r\n");
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }

    private static int indexOf(byte[] data, byte[] pattern, int from) {
        outer:
        for (int i = from; i <= data.length - pattern.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (data[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    // ---------------- 页面 ----------------

    private String pageUpload() {
        return "<!DOCTYPE html><html><head><meta charset='utf-8'><title>JDRead 传书</title></head>"
                + "<body style='font-family:sans-serif;margin:24px'>"
                + "<h2>JDRead 传书</h2>"
                + "<p>选好书点上传，文件会存到设备 <b>" + dir.getAbsolutePath() + "</b></p>"
                + "<form method='post' action='/upload' enctype='multipart/form-data'>"
                + "<p><input type='file' name='files' multiple style='font-size:16px'></p>"
                + "<p><input type='submit' value='上传到阅读器' style='font-size:18px;padding:8px 20px'></p>"
                + "</form>"
                + "<p style='color:#666'>支持一次选多本；上传完回设备桌面按「继续阅读」。</p>"
                + "<hr style='margin:24px 0'>"
                + "<h3>休眠海报（息屏画面）</h3>"
                + "<p>图片尺寸必须是 <b>" + Posters.W + " × " + Posters.H + "</b>（横版 1448×1072，系统待机按横屏解释），"
                + "尺寸不对会被<b>拒收</b>。</p>"
                + "<p style='color:#666'>建议：黑底白字或浅底深字、不要彩色（设备自动转 16 级灰 + Floyd-Steinberg 抖动）。"
                + "上传后到 设备 → 设置 → 显示 → 休眠海报 → 「立即应用」。</p>"
                + "<form method='post' action='/poster' enctype='multipart/form-data'>"
                + "<p><input type='file' name='poster' accept='image/png,image/jpeg' style='font-size:16px'></p>"
                + "<p><input type='submit' value='上传海报' style='font-size:18px;padding:8px 20px'></p>"
                + "</form>"
                + "</body></html>";
    }

    private String pagePosterResult(List<String> notes) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html><head><meta charset='utf-8'><title>海报上传结果</title></head>")
          .append("<body style='font-family:sans-serif;margin:24px'><h2>海报上传结果</h2><ul>");
        for (int i = 0; i < notes.size(); i++) {
            sb.append("<li>").append(notes.get(i)).append("</li>");
        }
        sb.append("</ul><p>应用方式：设备 → 设置 → 显示 → 休眠海报 → 「立即应用」。</p>")
          .append("<p><a href='/'>返回传书首页</a></p></body></html>");
        return sb.toString();
    }

    private String pageResult(List<String> notes) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html><head><meta charset='utf-8'><title>传书结果</title></head>")
          .append("<body style='font-family:sans-serif;margin:24px'><h2>传书结果</h2><ul>");
        for (int i = 0; i < notes.size(); i++) {
            sb.append("<li>").append(notes.get(i)).append("</li>");
        }
        sb.append("</ul><p><a href='/'>继续传书</a></p></body></html>");
        return sb.toString();
    }

    // ---------------- multipart 解析 ----------------

    private void saveParts(byte[] body, String contentType, List<String> notes) {
        String boundary = null;
        int bi = contentType.indexOf("boundary=");
        if (bi >= 0) {
            boundary = contentType.substring(bi + 9).trim();
            if (boundary.startsWith("\"") && boundary.endsWith("\"") && boundary.length() > 1) {
                boundary = boundary.substring(1, boundary.length() - 1);
            }
        }
        if (boundary == null || boundary.length() == 0) {
            notes.add("失败：没有从 Content-Type 解析到 boundary");
            return;
        }

        byte[] delim = ("--" + boundary).getBytes();
        int pos = indexOf(body, delim, 0);
        if (pos < 0) {
            notes.add("失败：body 里找不到分隔符 " + new String(delim));
            return;
        }
        while (pos >= 0) {
            int partStart = pos + delim.length;
            if (partStart + 1 < body.length && body[partStart] == '-' && body[partStart + 1] == '-') {
                break;
            }
            if (partStart + 1 < body.length && body[partStart] == 13 && body[partStart + 1] == 10) {
                partStart += 2;
            }
            int next = indexOf(body, delim, partStart);
            if (next < 0) {
                break;
            }
            int partEnd = next;
            if (partEnd >= 2 && body[partEnd - 2] == 13 && body[partEnd - 1] == 10) {
                partEnd -= 2;
            }
            saveOnePart(body, partStart, partEnd, notes);
            pos = next;
        }
    }

    /** P57：海报上传解析（multipart）——落点 Posters.DIR，尺寸必须 1072×1448 否则拒收 */
    private void savePosterParts(byte[] body, String contentType, List<String> notes) {
        String boundary = null;
        int bi = contentType.indexOf("boundary=");
        if (bi >= 0) {
            boundary = contentType.substring(bi + 9).trim();
            if (boundary.startsWith("\"") && boundary.endsWith("\"") && boundary.length() > 1) {
                boundary = boundary.substring(1, boundary.length() - 1);
            }
        }
        if (boundary == null || boundary.length() == 0) {
            notes.add("失败：没有解析到 boundary");
            return;
        }
        byte[] delim = ("--" + boundary).getBytes();
        int pos = indexOf(body, delim, 0);
        if (pos < 0) {
            notes.add("失败：body 里找不到分隔符");
            return;
        }
        int count = 0;
        while (pos >= 0 && count < 5) {
            int partStart = pos + delim.length;
            if (partStart + 1 < body.length && body[partStart] == '-' && body[partStart + 1] == '-') {
                break;
            }
            if (partStart + 1 < body.length && body[partStart] == 13 && body[partStart + 1] == 10) {
                partStart += 2;
            }
            int next = indexOf(body, delim, partStart);
            if (next < 0) {
                break;
            }
            int partEnd = next;
            if (partEnd >= 2 && body[partEnd - 2] == 13 && body[partEnd - 1] == 10) {
                partEnd -= 2;
            }
            saveOnePoster(body, partStart, partEnd, notes);
            count++;
            pos = next;
        }
    }

    private void saveOnePoster(byte[] body, int start, int end, List<String> notes) {
        int sep = indexOf(body, CRLFCRLF, start);
        if (sep < 0 || sep > end) {
            notes.add("跳过一个字段（找不到头部结束标记）");
            return;
        }
        String headers = new String(body, start, sep - start);
        int contentStart = sep + 4;
        String filename = extractFilename(headers);
        if (filename == null) {
            notes.add("跳过一个非文件字段");
            return;
        }
        filename = sanitize(filename);
        if (filename.length() == 0) {
            notes.add("没有选择图片——请先点「选择文件」选中海报图（1072×1448），再点上传");
            return;
        }
        // 只收图
        String low = filename.toLowerCase();
        if (!low.endsWith(".png") && !low.endsWith(".jpg") && !low.endsWith(".jpeg")) {
            notes.add("拒收 " + filename + "（只收 PNG/JPG）");
            return;
        }
        if (end - contentStart > 12 * 1024 * 1024) {
            notes.add("拒收 " + filename + "（超过 12MB）");
            return;
        }
        // 尺寸校验：只收 1072×1448（与屏幕 1:1）
        if (Posters.list().size() >= Posters.MAX_POSTERS) {
            notes.add("拒收 " + filename + "：海报最多 " + Posters.MAX_POSTERS + " 张（设备上先删几张）");
            return;
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        java.io.ByteArrayInputStream bin = new java.io.ByteArrayInputStream(body, contentStart, end - contentStart);
        BitmapFactory.decodeStream(bin, null, o);
        if (o.outWidth != Posters.W || o.outHeight != Posters.H) {
            notes.add("拒收 " + filename + "：尺寸 " + o.outWidth + "×" + o.outHeight
                    + "，必须是 " + Posters.W + "×" + Posters.H + "（请裁剪后再传）");
            return;
        }
        try {
            File out = Posters.saveUpload(filename, java.util.Arrays.copyOfRange(body, contentStart, end));
            notes.add("海报已收 " + filename + "（1072×1448 ✓）——设备上「立即应用」后息屏生效");
            log.onLine("海报已收 " + filename);
        } catch (Throwable e) {
            notes.add("保存失败 " + filename + "：" + e);
        }
    }

    private void saveOnePart(byte[] body, int start, int end, List<String> notes) {
        int sep = indexOf(body, CRLFCRLF, start);
        if (sep < 0 || sep > end) {
            notes.add("跳过一个字段（找不到头部结束标记）");
            return;
        }
        String headers = new String(body, start, sep - start);
        int contentStart = sep + 4;
        String filename = extractFilename(headers);
        if (filename == null) {
            notes.add("跳过一个非文件字段");
            return;
        }
        filename = sanitize(filename);
        if (filename.length() == 0) {
            notes.add("没有选择文件——请先点「选择文件」选中要传的内容，再点上传");
            return;
        }
        try {
            File out = new File(dir, filename);
            FileOutputStream fos = new FileOutputStream(out);
            fos.write(body, contentStart, end - contentStart);
            fos.close();
            notes.add("已保存 " + filename + "（" + (end - contentStart) + " 字节）");
            log.onLine("已保存 " + filename);
        } catch (IOException e) {
            notes.add("保存失败 " + filename + "：" + e);
            log.onLine("保存失败 " + filename + ": " + e);
        }
    }

    private static String extractFilename(String headers) {
        String key = "filename=\"";
        int i = headers.indexOf(key);
        if (i < 0) {
            return null;
        }
        int start = i + key.length();
        int end = headers.indexOf('"', start);
        if (end < 0) {
            return null;
        }
        return headers.substring(start, end);
    }

    private static String sanitize(String name) {
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c > 31 && c != ':' && c != '*' && c != '?' && c != '"' && c != '<' && c != '>' && c != '|') {
                sb.append(c);
            }
        }
        return sb.toString().trim();
    }
}
