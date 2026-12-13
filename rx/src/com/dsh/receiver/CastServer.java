package com.dsh.receiver;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.util.Base64;
import android.util.Log;
import android.view.Surface;

import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;

/**
 * 投影仪端投屏接收服务。
 *
 * 握手：EF52CAST 1 <w> <h> <csd0_b64> <csd1_b64>\n
 * 之后：4 字节大端长度 + H.264 access unit
 *
 * 并发：每个连接一条线程，用 generation 区分新旧；新连接进来会立刻关掉旧 socket，
 * 旧线程的收尾不会去释放新连接的解码器。
 */
public class CastServer {

    public static final int PORT = 9999;
    private static final String TAG = "EF52RX";

    public interface Listener {
        void onState(String text);

        /** 解码器配置好之后回调真实视频尺寸，界面按比例摆放 SurfaceView。 */
        void onVideoSize(int w, int h);
    }

    private final Listener listener;
    private final Object decLock = new Object();
    private volatile Surface surface;
    private ServerSocket server;
    private Thread acceptThread;
    private volatile boolean running;
    private volatile Socket client;
    private volatile int generation;
    private volatile MediaCodec decoder;

    public CastServer(Listener l) { this.listener = l; }

    public void setSurface(Surface s) {
        surface = s;
        report(s == null ? "Surface 已释放" : "Surface 就绪");
    }

    public void start() {
        if (running) return;
        running = true;
        acceptThread = new Thread(new Runnable() {
            public void run() { acceptLoop(); }
        }, "ef52-rx");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    public void stop() {
        running = false;
        closeQuietly(client);
        closeQuietly(server);
        synchronized (decLock) { releaseDecoder(); }
    }

    // ---------------- 监听 ----------------

    private void acceptLoop() {
        try {
            server = new ServerSocket(PORT);
            report("监听 " + PORT + "，等手机投屏");
            while (running) {
                final Socket s = server.accept();
                final int gen = ++generation;
                Socket old = client;
                client = s;
                if (old != null) closeQuietly(old); // 新连接顶掉旧的
                Thread t = new Thread(new Runnable() {
                    public void run() { serve(s, gen); }
                }, "ef52-rx-conn");
                t.setDaemon(true);
                t.start();
            }
        } catch (Exception e) {
            if (running) report("监听失败: " + e.getMessage());
        }
    }

    private void serve(Socket s, int gen) {
        try {
            s.setTcpNoDelay(true);
            InputStream in = s.getInputStream();
            String line = readLine(in, 2048);
            if (line == null) throw new IOException("对端没发握手");
            String[] p = line.trim().split(" ");
            if (p.length < 5 || !"EF52CAST".equals(p[0])) throw new IOException("握手格式不对: " + line);
            int w = Integer.parseInt(p[2]);
            int h = Integer.parseInt(p[3]);
            byte[] csd0 = p.length > 4 ? decode(p[4]) : null;
            byte[] csd1 = p.length > 5 ? decode(p[5]) : null;
            if (w <= 0 || h <= 0 || w > 4096 || h > 4096) throw new IOException("尺寸异常: " + w + "x" + h);

            waitForSurface(3000);
            if (surface == null) throw new IOException("没有可用的 Surface");
            synchronized (decLock) {
                if (gen != generation) return;
                configureDecoder(w, h, csd0, csd1);
            }
            if (listener != null) listener.onVideoSize(w, h);
            report("投屏中 " + w + "x" + h);

            long pts = 0;
            // PTS 用实际到达时间而非固定 30fps 步长：手机端推 60fps 时渲染才能跟上
            long startNs = System.nanoTime();
            MediaCodec.BufferInfo outInfo = new MediaCodec.BufferInfo();
            while (running && gen == generation) {
                int len = readInt(in);
                if (len <= 0 || len > 8 * 1024 * 1024) throw new IOException("帧长度异常: " + len);
                byte[] data = readN(in, len);
                MediaCodec dec = decoder;
                if (dec == null) break;

                int idx;
                try {
                    idx = dec.dequeueInputBuffer(15000);
                } catch (IllegalStateException gone) {
                    break;
                }
                if (idx >= 0) {
                    ByteBuffer ib = dec.getInputBuffer(idx);
                    if (ib != null) {
                        ib.clear();
                        ib.put(data);
                        dec.queueInputBuffer(idx, 0, data.length, pts, 0);
                        pts = (System.nanoTime() - startNs) / 1000; // 微秒，跟随真实到达速率
                    }
                }
                int oidx;
                try {
                    while ((oidx = dec.dequeueOutputBuffer(outInfo, 0)) >= 0) {
                        dec.releaseOutputBuffer(oidx, true);
                    }
                } catch (IllegalStateException gone) {
                    break;
                }
            }
        } catch (Exception e) {
            if (gen == generation) report("连接结束: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
        } finally {
            closeQuietly(s);
            if (gen == generation) {
                client = null;
                synchronized (decLock) { releaseDecoder(); }
            }
        }
    }

    // ---------------- 解码器 ----------------

    private void configureDecoder(int w, int h, byte[] csd0, byte[] csd1) throws Exception {
        releaseDecoder();
        MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", w, h);
        if (csd0 != null) fmt.setByteBuffer("csd-0", ByteBuffer.wrap(csd0));
        if (csd1 != null) fmt.setByteBuffer("csd-1", ByteBuffer.wrap(csd1));
        MediaCodec dec = MediaCodec.createDecoderByType("video/avc");
        dec.configure(fmt, surface, null, 0);
        dec.start();
        decoder = dec;
    }

    private void releaseDecoder() {
        MediaCodec d = decoder;
        decoder = null;
        if (d != null) {
            try { d.stop(); } catch (Exception ignored) { }
            try { d.release(); } catch (Exception ignored) { }
        }
    }

    private void waitForSurface(int ms) {
        long end = System.currentTimeMillis() + ms;
        while (surface == null && System.currentTimeMillis() < end) {
            try { Thread.sleep(80); } catch (InterruptedException ignored) { }
        }
    }

    // ---------------- IO ----------------

    private static String readLine(InputStream in, int max) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') return sb.toString();
            if (c != '\r') sb.append((char) c);
            if (sb.length() > max) throw new IOException("握手行过长");
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private static int readInt(InputStream in) throws IOException {
        byte[] b = readN(in, 4);
        return ((b[0] & 0xff) << 24) | ((b[1] & 0xff) << 16) | ((b[2] & 0xff) << 8) | (b[3] & 0xff);
    }

    private static byte[] readN(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new IOException("连接断开");
            off += r;
        }
        return b;
    }

    private static byte[] decode(String s) {
        if (s == null || s.length() == 0 || "-".equals(s)) return null;
        try { return Base64.decode(s, Base64.DEFAULT); } catch (Exception e) { return null; }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (Exception ignored) { }
    }

    private void report(String s) {
        Log.i(TAG, s);
        if (listener != null) listener.onState(s);
    }
}
