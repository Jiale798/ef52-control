package com.dsh.ef52;

/**
 * 共享的投影仪 ADB 连接（TCP 5555）。
 * 投屏拉起接收端、显示模式切换、内存清理、自动梯形校正都复用这一条连接，
 * 内部串行 + 失败自动重连一次，避免并发 exec 在同一个流上踩包。
 */
public class Remote {

    private AdbClient adb;
    private String host;
    private int port = 5555;
    private final Object lock = new Object();

    public boolean ready() {
        synchronized (lock) { return adb != null && adb.isConnected(); }
    }

    public String target() {
        synchronized (lock) { return host + ":" + port; }
    }

    public void connect(String host, int port) throws Exception {
        synchronized (lock) {
            if (adb != null) { adb.close(); adb = null; }
            AdbClient c = new AdbClient();
            c.connect(host, port);
            adb = c;
            this.host = host;
            this.port = port;
        }
    }

    public void close() {
        synchronized (lock) {
            if (adb != null) { adb.close(); adb = null; }
        }
    }

    /** 串行执行一条命令；连接失效时重连后重试一次。 */
    public String exec(String cmd) throws Exception {
        synchronized (lock) {
            if (adb == null) throw new Exception("投影仪 ADB 未连接（先在「连接 ADB」里连一次）");
            try {
                return adb.exec(cmd);
            } catch (Exception first) {
                try { adb.close(); } catch (Exception ignored) { }
                adb = null;
                AdbClient c = new AdbClient();
                c.connect(host, port);
                adb = c;
                return adb.exec(cmd);
            }
        }
    }
}
