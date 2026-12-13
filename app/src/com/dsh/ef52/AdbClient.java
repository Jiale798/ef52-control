package com.dsh.ef52;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.zip.CRC32;

/**
 * 极简 ADB 客户端（TCP 5555）：CNXN → AUTH(RSA) → OPEN shell。
 * 用于让手机 App 直接以 shell 身份在投影仪上执行 input / settings 等命令，
 * 从而把触控板变成真正能在投影画面上显示的鼠标指针。
 */
public class AdbClient {

    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;

    private static final String PRIVATE_KEY_PEM = "";

    private Socket socket;
    private InputStream in;
    private OutputStream out;
    private int localId = 1;
    private RSAPrivateCrtKey key;
    private String pubKeyBase64;
    private volatile boolean open;

    private Shell shell;

    /** 交互式 shell 会话：写命令即执行，输出由后台线程丢弃。 */
    public static class Shell {
        private final AdbClient c;
        private final int remoteId;
        private final int localId;
        private final StringBuilder tail = new StringBuilder();
        private volatile boolean alive = true;

        Shell(AdbClient c, int remoteId, int localId) {
            this.c = c;
            this.remoteId = remoteId;
            this.localId = localId;
        }

        public boolean isAlive() { return alive; }

        public String tail() { return tail.toString(); }

        public void write(String cmd) throws Exception {
            c.send(A_WRTE, remoteId, localId, (cmd + "\n").getBytes("UTF-8"));
        }

        void onData(byte[] d) {
            synchronized (tail) {
                tail.append(new String(d, 0, d.length));
                if (tail.length() > 2000) tail.delete(0, tail.length() - 2000);
            }
        }

        void onClose() { alive = false; }
    }

    public void connect(String host, int port) throws Exception {
        socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 6000);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(8000);
        in = socket.getInputStream();
        out = socket.getOutputStream();
        loadKey();

        send(A_CNXN, 0x01000000, 256 * 1024, "host::\u0000".getBytes("UTF-8"));
        boolean authed = false;
        for (int i = 0; i < 6; i++) {
            Packet p = recv();
            if (p.cmd == A_AUTH) {
                if (p.arg0 == 1) {
                    send(A_AUTH, 2, 0, signToken(p.data));
                } else {
                    send(A_AUTH, 3, 0, (pubKeyBase64 + "\u0000").getBytes("UTF-8"));
                }
            } else if (p.cmd == A_CNXN) {
                authed = true;
                break;
            } else {
                break;
            }
        }
        if (!authed) throw new Exception("ADB 认证失败（投影仪未授权这台手机的公钥）");
        open = true;
    }

    public boolean isConnected() { return open && socket != null && socket.isConnected(); }

    /** 打开交互式 shell 并启动读线程。 */
    public Shell openShell() throws Exception {
        int lid = localId++;
        send(A_OPEN, lid, 0, "shell:\u0000".getBytes("UTF-8"));
        Packet p = recv();
        if (p.cmd != A_OKAY) throw new Exception("打开 shell 失败");
        final Shell s = new Shell(this, p.arg0, lid);
        final AdbClient self = this;
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    while (s.isAlive()) {
                        Packet q = self.recv();
                        if (q.cmd == A_WRTE) {
                            s.onData(q.data);
                            self.send(A_OKAY, q.arg0, q.arg1, new byte[0]);
                        } else if (q.cmd == A_CLSE) {
                            s.onClose();
                            break;
                        } else if (q.cmd == A_OKAY) {
                            // 命令已接收
                        }
                    }
                } catch (Exception e) {
                    s.onClose();
                }
            }
        });
        t.setDaemon(true);
        t.start();
        shell = s;
        return s;
    }

    /** 一次性执行命令（打开 shell:cmd，读完关闭）。 */
    public String exec(String cmd) throws Exception {
        int lid = localId++;
        send(A_OPEN, lid, 0, ("shell:" + cmd + "\u0000").getBytes("UTF-8"));
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int rid = -1;
        // 长命令（精简/回滚含多步 pm、sleep）会跑超过默认 8 秒读超时，
        // 这里临时放宽到 60 秒，读完恢复，避免命令被截断只执行一半。
        socket.setSoTimeout(60000);
        try {
            while (true) {
                Packet p = recv();
                if (p.cmd == A_OKAY) {
                    rid = p.arg0;
                } else if (p.cmd == A_WRTE) {
                    bos.write(p.data);
                    send(A_OKAY, p.arg0, p.arg1, new byte[0]);
                } else if (p.cmd == A_CLSE) {
                    break;
                }
            }
        } finally {
            socket.setSoTimeout(8000);
        }
        return new String(bos.toByteArray(), "UTF-8");
    }

    public void close() {
        open = false;
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
    }

    // ---------------- 协议底层 ----------------

    private static class Packet {
        int cmd, arg0, arg1;
        byte[] data;
    }

    private void send(int cmd, int a0, int a1, byte[] data) throws Exception {
        CRC32 crc = new CRC32();
        crc.update(data);
        ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt((int) crc.getValue())
                .putInt(cmd ^ 0xffffffff);
        b.put(data);
        out.write(b.array());
        out.flush();
    }

    private Packet recv() throws Exception {
        byte[] hdr = readFully(24);
        ByteBuffer b = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN);
        Packet p = new Packet();
        p.cmd = b.getInt();
        p.arg0 = b.getInt();
        p.arg1 = b.getInt();
        int len = b.getInt();
        b.getInt(); // crc
        b.getInt(); // magic
        if (len < 0 || len > 1024 * 1024) throw new Exception("ADB 包长度异常: " + len);
        p.data = len == 0 ? new byte[0] : readFully(len);
        return p;
    }

    private byte[] readFully(int n) throws Exception {
        byte[] buf = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(buf, off, n - off);
            if (r < 0) throw new Exception("ADB 连接中断");
            off += r;
        }
        return buf;
    }

    private void loadKey() throws Exception {
        if (PEM_BODY.startsWith("<")) throw new Exception("未配置 ADB 私钥：请在 AdbClient.java 填入你自己的投影仪私钥");
        String body = PEM_BODY.replaceAll("\\s", "");
        byte[] der = android.util.Base64.decode(body, android.util.Base64.DEFAULT);
        KeyFactory kf = KeyFactory.getInstance("RSA");
        key = (RSAPrivateCrtKey) kf.generatePrivate(new PKCS8EncodedKeySpec(der));
        pubKeyBase64 = PUB_KEY_B64.trim().split(" ")[0];
    }

    /** adb 的 AUTH 是"对 token 直接做 PKCS#1 v1.5 私钥运算"，token 本身即 SHA1 摘要。 */
    private byte[] signToken(byte[] token) throws Exception {
        byte[] digestInfo = concat(hex("3021300906052b0e03021a05000414"), token);
        BigInteger n = key.getModulus();
        BigInteger d = key.getPrivateExponent();
        int k = (n.bitLength() + 7) / 8;
        int ps = k - digestInfo.length - 3;
        byte[] em = new byte[k];
        em[0] = 0x00;
        em[1] = 0x01;
        for (int i = 0; i < ps; i++) em[2 + i] = (byte) 0xff;
        em[2 + ps] = 0x00;
        System.arraycopy(digestInfo, 0, em, 3 + ps, digestInfo.length);
        BigInteger m = new BigInteger(1, em);
        BigInteger s = m.modPow(d, n);
        byte[] raw = s.toByteArray();
        byte[] res = new byte[k];
        int copy = Math.min(raw.length, k);
        System.arraycopy(raw, raw.length - copy, res, k - copy, copy);
        return res;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private static byte[] hex(String s) {
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++) {
            r[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return r;
    }

    // 已授权到投影仪的密钥（adb_keys 里那条），换成自己的即可
    static final String PEM_BODY = "<YOUR_ADB_PRIVATE_KEY_PEM_BODY>";
    static final String PUB_KEY_B64 = "<YOUR_ADB_PUBLIC_KEY_B64>";
}
