package com.dsh.ef52;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Random;

/**
 * 爱普生 EF-52（HB76）固件 pjctl 客户端。
 * 协议：POST /api/pjctl，Digest 认证（realm=Secret Zone，账号同平台共用固定值），
 * 请求体 {"id":CMD,"size":参数个数,"params":"..."}。
 */
public class PjctlClient {

    public static final String DEFAULT_HOST = "192.168.0.136";
    public static final int DEFAULT_PORT = 8080;

    private static final String USER = "EPSONICL";
    private static final String PASS = "qYT_h*Gm+RLx7|,Z!D##q6z%dQSc3vn/";
    private static final String PATH = "/api/pjctl";

    private final String host;
    private final int port;
    private String nonce;
    private String qop;
    private String opaque;
    private int nc = 0;
    private String lastError = "";

    public PjctlClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public String getHost() { return host; }
    public String getLastError() { return lastError; }

    private String url() { return "http://" + host + ":" + port + PATH; }

    /** 发送一条命令，返回 response 字段；resultCode!=0 时抛异常。 */
    public String call(String cmd, String params) throws Exception {
        JSONObject body = new JSONObject();
        body.put("id", cmd);
        if (params == null || params.length() == 0) {
            body.put("size", 0);
        } else {
            body.put("size", params.trim().split(" +").length);
            body.put("params", params);
        }
        String payload = body.toString();

        JSONObject resp = post(payload, true);
        if (resp == null) {
            // 首包必然 401：post() 已解析质询并缓存 nonce，这里带认证重发一次
            resp = post(payload, true);
        }
        if (resp == null) throw new Exception("认证失败或连接失败: " + lastError);

        int code = resp.optInt("resultCode", -1);
        String r = resp.optString("response", "");
        if (code != 0) {
            throw new Exception(cmd + " 返回 " + resp.optString("configResultCode", "FAIL")
                    + " (resultCode=" + code + ")");
        }
        return r;
    }

    /** 返回完整 JSON（诊断用）。 */
    public JSONObject callRaw(String cmd, String params) throws Exception {
        JSONObject body = new JSONObject();
        body.put("id", cmd);
        if (params == null || params.length() == 0) body.put("size", 0);
        else {
            body.put("size", params.trim().split(" +").length);
            body.put("params", params);
        }
        JSONObject resp = post(body.toString(), true);
        if (resp == null) resp = post(body.toString(), true);
        if (resp == null) throw new Exception("认证失败: " + lastError);
        return resp;
    }

    private JSONObject post(String payload, boolean withAuth) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url()).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(6000);
            c.setReadTimeout(12000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("User-Agent", "EF52-Control/1.0");
            if (withAuth && nonce != null) {
                c.setRequestProperty("Authorization", authHeader());
            }
            OutputStream os = c.getOutputStream();
            os.write(payload.getBytes("UTF-8"));
            os.flush();
            os.close();

            int code = c.getResponseCode();
            if (code == 401) {
                String challenge = c.getHeaderField("WWW-Authenticate");
                if (challenge != null) {
                    parseChallenge(challenge);
                    lastError = "收到 401 质询，已刷新 nonce";
                } else {
                    lastError = "401 无质询头";
                }
                return null;
            }
            InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (is == null) {
                lastError = "HTTP " + code + " 无响应体";
                return null;
            }
            String text = read(is);
            lastError = "HTTP " + code;
            try {
                return new JSONObject(text);
            } catch (Exception e) {
                lastError = "非 JSON 响应: " + text.substring(0, Math.min(120, text.length()));
                return null;
            }
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String read(InputStream is) throws Exception {
        BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        return sb.toString();
    }

    private void parseChallenge(String header) {
        String h = header;
        if (h.startsWith("Digest ")) h = h.substring(7);
        String[] parts = h.split(",");
        for (String p : parts) {
            String[] kv = p.trim().split("=", 2);
            if (kv.length != 2) continue;
            String k = kv[0].trim().toLowerCase(Locale.US);
            String v = kv[1].trim();
            if (v.startsWith("\"") && v.endsWith("\"") && v.length() >= 2) {
                v = v.substring(1, v.length() - 1);
            }
            if (k.equals("nonce")) nonce = v;
            else if (k.equals("qop")) qop = v;
            else if (k.equals("opaque")) opaque = v;
        }
        nc = 0;
    }

    private String authHeader() {
        nc++;
        String ncHex = String.format(Locale.US, "%08x", nc);
        String cnonce = String.format(Locale.US, "%08x", new Random().nextInt());
        String realm = "Secret Zone";
        String ha1 = md5(USER + ":" + realm + ":" + PASS);
        String ha2 = md5("POST:" + PATH);
        String response;
        if (qop != null && qop.contains("auth")) {
            response = md5(ha1 + ":" + nonce + ":" + ncHex + ":" + cnonce + ":auth:" + ha2);
        } else {
            response = md5(ha1 + ":" + nonce + ":" + ha2);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Digest username=\"").append(USER).append("\"");
        sb.append(", realm=\"").append(realm).append("\"");
        sb.append(", nonce=\"").append(nonce).append("\"");
        sb.append(", uri=\"").append(PATH).append("\"");
        sb.append(", response=\"").append(response).append("\"");
        sb.append(", algorithm=MD5");
        if (qop != null && qop.contains("auth")) {
            sb.append(", qop=auth, nc=").append(ncHex).append(", cnonce=\"").append(cnonce).append("\"");
        }
        if (opaque != null) sb.append(", opaque=\"").append(opaque).append("\"");
        return sb.toString();
    }

    static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(Locale.US, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** 按键：走 NOTIFY_KEYEVENT。 */
    public String key(int keycode) throws Exception {
        return call("NOTIFY_KEYEVENT", String.valueOf(keycode));
    }

    // ---- Android KeyEvent 常量（避免依赖 KeyEvent 类） ----
    public static final int KEY_HOME = 3;
    public static final int KEY_BACK = 4;
    public static final int KEY_UP = 19;
    public static final int KEY_DOWN = 20;
    public static final int KEY_LEFT = 21;
    public static final int KEY_RIGHT = 22;
    public static final int KEY_ENTER = 23;
    public static final int KEY_VOL_UP = 24;
    public static final int KEY_VOL_DOWN = 25;
    public static final int KEY_POWER = 26;
    public static final int KEY_MENU = 82;
    public static final int KEY_PLAY_PAUSE = 85;
    public static final int KEY_NEXT = 87;
    public static final int KEY_PREV = 88;
    public static final int KEY_MUTE = 164;
}
