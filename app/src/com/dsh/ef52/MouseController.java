package com.dsh.ef52;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * 投影仪上的"鼠标"：
 *  · 指针：由投影仪端的「EF52 指针」(com.dsh.cursor) 叠加层绘制，手机通过 TCP 7777 推坐标，画面里能看到箭头；
 *  · 点击：通过 ADB shell 在投影仪上执行 input tap，命中当前指针位置。
 * 两者都走局域网，不需要投影仪 root。
 */
public class MouseController {

    private static final int CURSOR_PORT = 7777;

    private AdbClient adb;
    private final Object adbLock = new Object();
    private Socket cursorSock;
    private OutputStream cursorOut;
    private int width = 1920;
    private int height = 1080;
    private float x, y;
    private String host;
    private boolean on;
    private final Object lock = new Object();
    private volatile boolean pending;
    private volatile boolean writerRun;
    private Thread writer;

    public boolean isOn() { return on; }

    public String posText() {
        return (int) x + "," + (int) y + "  @" + width + "x" + height;
    }

    public void enable(String host, int adbPort) throws Exception {
        this.host = host;
        // 初始化用独立连接（exec 是一次性流），交互式 shell 另开一条，避免同一连接上多流互相踩包
        AdbClient setup = new AdbClient();
        setup.connect(host, adbPort);
        String size = setup.exec("wm size");
        width = 1920;
        height = 1080;
        for (String line : size.split("\n")) {
            line = line.trim();
            if (line.startsWith("Override size:") || line.startsWith("Physical size:")) {
                String[] p = line.substring(line.indexOf(':') + 1).trim().split("x");
                if (p.length == 2) {
                    try {
                        width = Integer.parseInt(p[0].trim());
                        height = Integer.parseInt(p[1].trim());
                    } catch (Exception ignored) { }
                }
                if (line.startsWith("Override")) break;
            }
        }
        // 指针叠加层：确认权限并拉起投影仪端服务。
        // 注意：不能只看 pidof —— 进程空壳活着不代表 7777 在监听，必须实测端口。
        setup.exec("appops set com.dsh.cursor SYSTEM_ALERT_WINDOW allow");
        boolean listening = isListening(setup);
        if (!listening) {
            // 先杀掉残留空壳，再重启，保证 Service 真正 onCreate 并监听 7777
            setup.exec("am force-stop com.dsh.cursor");
            Thread.sleep(300);
            setup.exec("am start -n com.dsh.cursor/.MainActivity");
            Thread.sleep(1500);
            // 起不来的话再给一次机会
            if (!isListening(setup)) {
                setup.exec("am start -n com.dsh.cursor/.MainActivity");
                Thread.sleep(1500);
            }
        }
        setup.close();
        adb = new AdbClient();
        adb.connect(host, adbPort);

        cursorSock = new Socket();
        Exception last = null;
        for (int i = 0; i < 6; i++) {
            try {
                cursorSock = new Socket();
                cursorSock.connect(new InetSocketAddress(host, CURSOR_PORT), 2500);
                last = null;
                break;
            } catch (Exception e) {
                last = e;
                Thread.sleep(600);
            }
        }
        if (last != null) throw last;
        cursorSock.setTcpNoDelay(true);
        cursorOut = cursorSock.getOutputStream();

        x = width / 2f;
        y = height / 2f;
        startWriter();
        on = true;
        writeNow("show" + String.valueOf((char) 10));
        pushCursor();
    }

    /** 检查投影仪 7777 端口是否真的在监听（比 pidof 可靠）。 */
    private boolean isListening(AdbClient adb) {
        try {
            String out = adb.exec("cat /proc/net/tcp /proc/net/tcp6 2>/dev/null | grep -i ':1E61' | head -1");
            return out != null && out.trim().length() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    public void disable() {
        final OutputStream out = cursorOut;
        on = false;
        writerRun = false;
        synchronized (lock) { lock.notifyAll(); }
        new Thread(new Runnable() {
            public void run() {
                try {
                    if (out != null) {
                        out.write("hide\n".getBytes("UTF-8"));
                        out.flush();
                        Thread.sleep(150);
                    }
                } catch (Exception ignored) { }
                try { if (cursorSock != null) cursorSock.close(); } catch (Exception ignored) { }
                try { if (adb != null) adb.close(); } catch (Exception ignored) { }
            }
        }).start();
    }

    /** UI 线程只登记坐标，真正的写 socket 交给 writer 线程（Android 禁止主线程网络）。 */
    private void pushCursor() {
        synchronized (lock) {
            pending = true;
            lock.notifyAll();
        }
    }

    private void startWriter() {
        writerRun = true;
        writer = new Thread(new Runnable() {
            public void run() {
                while (writerRun) {
                    synchronized (lock) {
                        if (!pending) {
                            try { lock.wait(500); } catch (InterruptedException ignored) { }
                            continue;
                        }
                        pending = false;
                    }
                    writeNow((int) x + " " + (int) y + String.valueOf((char) 10));
                }
            }
        });
        writer.setDaemon(true);
        writer.start();
    }

    private void writeNow(String msg) {
        if (cursorOut == null && cursorSock == null) return;
        try {
            if (cursorOut == null) throw new Exception("no stream");
            cursorOut.write(msg.getBytes("UTF-8"));
            cursorOut.flush();
        } catch (Exception e) {
            android.util.Log.w("EF52M", "write fail: " + e);
            try {
                if (cursorSock != null) cursorSock.close();
                cursorSock = new Socket();
                cursorSock.connect(new InetSocketAddress(host, CURSOR_PORT), 2000);
                cursorSock.setTcpNoDelay(true);
                cursorOut = cursorSock.getOutputStream();
                cursorOut.write(msg.getBytes("UTF-8"));
                cursorOut.flush();
                android.util.Log.i("EF52M", "reconnected");
            } catch (Exception e2) {
                android.util.Log.e("EF52M", "reconnect fail: " + e2);
            }
        }
    }

    /** 把指针放回画面正中心。 */
    public void center() {
        x = width / 2f;
        y = height / 2f;
        pushCursor();
    }

    public void moveBy(float dx, float dy, float sensitivity) {
        if (!on) return;
        x = clamp(x + dx * sensitivity, 0, width - 1);
        y = clamp(y + dy * sensitivity, 0, height - 1);
        pushCursor();
    }

    /** 在投影仪上执行一条命令（后台线程，串行，避免并发踩包）。 */
    private void runAsync(final String cmd) {
        if (!on || adb == null) return;
        new Thread(new Runnable() {
            public void run() {
                synchronized (adbLock) {
                    try {
                        adb.exec(cmd);
                    } catch (Exception e) {
                        android.util.Log.w("EF52M", "exec fail: " + cmd + " -> " + e);
                    }
                }
            }
        }).start();
    }

    /** 左键单击：投到当前指针位置。 */
    public void click() {
        if (!on) return;
        runAsync("input tap " + (int) x + " " + (int) y);
    }

    /** 滚轮：dy>0 向下滚。 */
    public void scroll(int dy) {
        if (!on) return;
        runAsync("input roll 0 " + dy);
    }

    public void doubleClick() {
        if (!on) return;
        runAsync("input tap " + (int) x + " " + (int) y + "; sleep 0.08; input tap " + (int) x + " " + (int) y);
    }

    public void longPress() {
        if (!on) return;
        runAsync("input swipe " + (int) x + " " + (int) y + " " + (int) x + " " + (int) y + " 800");
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
