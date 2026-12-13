package com.dsh.ef52;

import android.util.Base64;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Random;

/**
 * 官方「投影助手」微信小程序用的控制通道：投影仪 7272 端口上的 WebSocket。
 *
 * 实测（HB76）：
 *  · 服务端是 com.epson.projector.product.frameworks.miniapp.receiver；
 *  · 客户端发一行 JSON，message 字段是 AES 加密后的业务指令，
 *    服务端解密后执行，响应同样加密；
 *  · {"action":"autoKeyStone"} 就是小程序里「一键校正」真正调用的东西，
 *    我们直接复用它的密文，不需要知道密钥（加密是确定性的，同一明文密文相同）。
 *
 * 这条通道和 8080 的 pjctl 是两个独立后端：pjctl 的 NOTIFY_AUTO_CORRECTION 是空壳，
 * 而这里会真正驱动光机做梯形校正。
 */
public final class MiniAppClient {

    public static final int PORT = 7272;

    /** {"action":"autoKeyStone"} 的密文（AES，固定明文 → 固定密文）。 */
    private static final String CIPHER_AUTO_KEYSTONE = "yEmTtX+G0tMcAK1C2OC05I8tD1shPsOj3w==";

    private MiniAppClient() { }

    /** 触发投影仪的一键自动梯形校正。 */
    public static String autoKeystone(String host, String deviceId) throws Exception {
        String payload = "{\"deviceId\":\"" + escape(deviceId) + "\",\"deviceType\":\"Phone\","
                + "\"ext\":\"\",\"message\":\"" + CIPHER_AUTO_KEYSTONE + "\","
                + "\"time\":" + System.currentTimeMillis() + ",\"type\":\"WebApiEvent\"}";
        String resp = roundTrip(host, payload);
        if (resp == null || resp.length() == 0) throw new Exception("投影仪没有返回结果");
        if (resp.contains("\"code\":0")) return "投影仪已执行自动梯形校正";
        return "投影仪返回：" + resp;
    }

    /** 只跑一次握手，用来判断 7272 通道是否可用。 */
    public static boolean reachable(String host) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, PORT), 2000);
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    // ---------------- WebSocket 最小实现 ----------------

    private static String roundTrip(String host, String payload) throws Exception {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, PORT), 4000);
            s.setSoTimeout(6000);
            s.setTcpNoDelay(true);

            byte[] nonce = new byte[16];
            new Random().nextBytes(nonce);
            String key = Base64.encodeToString(nonce, Base64.NO_WRAP);

            String req = "GET / HTTP/1.1\r\n"
                    + "Host: " + host + ":" + PORT + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + key + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n\r\n";
            OutputStream out = s.getOutputStream();
            out.write(req.getBytes("UTF-8"));
            out.flush();

            String head = readHeaders(s.getInputStream());
            if (!head.contains("101")) throw new Exception("WebSocket 握手失败：" + head.split("\r\n")[0]);

            writeText(out, payload);
            return readText(s.getInputStream());
        } finally {
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    private static String readHeaders(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            sb.append((char) c);
            if (sb.length() >= 4 && sb.substring(sb.length() - 4).equals("\r\n\r\n")) break;
            if (sb.length() > 8192) break;
        }
        return sb.toString();
    }

    private static void writeText(OutputStream out, String text) throws Exception {
        byte[] data = text.getBytes("UTF-8");
        byte[] mask = new byte[4];
        new Random().nextBytes(mask);

        java.io.ByteArrayOutputStream frame = new java.io.ByteArrayOutputStream();
        frame.write(0x81); // FIN + text
        if (data.length < 126) {
            frame.write(0x80 | data.length);
        } else if (data.length < 65536) {
            frame.write(0x80 | 126);
            frame.write((data.length >> 8) & 0xff);
            frame.write(data.length & 0xff);
        } else {
            frame.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) frame.write((int) (((long) data.length >> (8 * i)) & 0xff));
        }
        frame.write(mask, 0, 4);
        for (int i = 0; i < data.length; i++) {
            frame.write(data[i] ^ mask[i % 4]);
        }
        out.write(frame.toByteArray());
        out.flush();
    }

    private static String readText(InputStream in) throws Exception {
        int b0 = in.read();
        int b1 = in.read();
        if (b0 < 0 || b1 < 0) return null;
        int len = b1 & 0x7f;
        if (len == 126) {
            len = ((in.read() & 0xff) << 8) | (in.read() & 0xff);
        } else if (len == 127) {
            long l = 0;
            for (int i = 0; i < 8; i++) l = (l << 8) | (in.read() & 0xff);
            len = (int) l;
        }
        if (len <= 0) return "";
        byte[] data = new byte[len];
        int off = 0;
        while (off < len) {
            int r = in.read(data, off, len - off);
            if (r < 0) break;
            off += r;
        }
        return new String(data, 0, off, "UTF-8");
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "").replace("\"", "");
    }
}
