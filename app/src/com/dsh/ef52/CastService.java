package com.dsh.ef52;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.util.DisplayMetrics;
import android.view.Display;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Base64;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;

import com.dsh.ef52.state.CastState;

/**
 * 手机屏幕推流（投屏）前台服务。
 *
 * 链路：MediaProjection 抓屏 → MediaCodec(H.264) → TCP 9999 → 投影仪端 EF52-Receiver 解码。
 * 握手一行：EF52CAST 1 <w> <h> <csd0_b64> <csd1_b64>
 * 随后每帧：4 字节大端长度 + H.264 access unit。
 *
 * 生命周期约定：
 *  · stop 只置标志 + 关 socket，不碰编解码器；
 *  · 编码器 / VirtualDisplay / MediaProjection 全部由 worker 线程在 finally 里释放，
 *    避免主线程释放、worker 线程仍在 dequeue 造成的 IllegalStateException；
 *  · 用户从系统状态栏停止投屏时，MediaProjection.Callback#onStop 会把服务一起收掉。
 */
public class CastService extends Service {

    public static final String ACTION_STOP = "com.dsh.ef52.CAST_STOP";
    public static final int PORT = 9999;
    /** 推流帧率：60fps（投影仪显示需切到 60Hz 模式才能真正跑满）。 */
    public static final int CAST_FPS = 60;


    private volatile boolean stop;
    private Thread worker;
    private volatile MediaProjection projection;
    private volatile MediaCodec codec;
    private volatile VirtualDisplay display;
    private volatile Socket peer;
    private volatile OutputStream out;

    private int vw = 1280, vh = 720, dpi = 240;
    private String host = PjctlClient.DEFAULT_HOST;
    private byte[] csd0, csd1;
    private long lastConnectTry;

    /** 旋转自适应：监听屏幕旋转，尺寸变化时重建编码器。 */
    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayListener;
    private volatile int pendingW, pendingH, pendingDpi; // 非 0 表示有新的尺寸待应用

    private final MediaProjection.Callback projectionCb = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            // 用户从系统「停止投屏」时走到这里：系统已经收回画面，我们跟着收尾
            shutdownService("系统停止投屏");
        }
    };

    @Override
    public IBinder onBind(Intent intent) { return null; }

    // ---------------- 入口 ----------------

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            shutdownService("用户停止");
            return START_NOT_STICKY;
        }
        foreground();
        if (intent == null) { shutdownService("空启动"); return START_NOT_STICKY; }

        host = intent.getStringExtra("host") != null ? intent.getStringExtra("host") : host;
        vw = clampDim(intent.getIntExtra("w", 1280));
        vh = clampDim(intent.getIntExtra("h", 720));
        dpi = intent.getIntExtra("dpi", 240);
        final int resultCode = intent.getIntExtra("resultCode", 0);
        final Intent data = intent.getParcelableExtra("data");

        if (CastState.get().running) return START_NOT_STICKY;
        CastState.get().running = true;
        setupDisplayListener();
        CastState.get().frames = 0;
        CastState.get().sentBytes = 0;
        csd0 = null;
        csd1 = null;
        lastConnectTry = 0;
        CastState.get().state = "初始化编码器 " + vw + "x" + vh;

        worker = new Thread(new Runnable() {
            public void run() { pipe(resultCode, data); }
        }, "ef52-cast");
        worker.setDaemon(true);
        worker.start();
        return START_NOT_STICKY;
    }

    // ---------------- 推流主循环 ----------------

    private void pipe(int resultCode, Intent data) {
        try {
            MediaProjectionManager mpm =
                    (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            MediaProjection mp = mpm.getMediaProjection(resultCode, data);
            if (mp == null) throw new Exception("系统未返回投屏会话（授权被拒？）");
            projection = mp;
            mp.registerCallback(projectionCb, new Handler(Looper.getMainLooper()));

            MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", vw, vh);
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrateFor(vw, vh));
            fmt.setInteger(MediaFormat.KEY_FRAME_RATE, CAST_FPS);
            fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            MediaCodec enc = MediaCodec.createEncoderByType("video/avc");
            codec = enc;
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            display = mp.createVirtualDisplay("ef52cast", vw, vh, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
                            | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC,
                    enc.createInputSurface(), null, null);
            enc.start();
            setRepeatPrevFrame(enc);
            CastState.get().state = "抓屏中，等待投影仪";

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (!stop) {
                // 手机旋转了：重建编码器 + VirtualDisplay，让推流尺寸跟着转
                if (pendingW > 0 && pendingH > 0
                        && (pendingW != vw || pendingH != vh)) {
                    MediaCodec newEnc = rebuild(enc, pendingW, pendingH, pendingDpi > 0 ? pendingDpi : dpi);
                    if (newEnc != null) enc = newEnc;
                    info = new MediaCodec.BufferInfo();
                    continue;
                }

                // 没连上就定时重试：投影仪接收端可能是刚被拉起来的
                if (out == null) maybeConnect();

                int idx = enc.dequeueOutputBuffer(info, 10000);
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = enc.getOutputFormat();
                    csd0 = bytes(of.getByteBuffer("csd-0"));
                    csd1 = bytes(of.getByteBuffer("csd-1"));
                    if (csd0 != null) maybeConnect();
                } else if (idx >= 0) {
                    if (info.size > 0) {
                        ByteBuffer buf = enc.getOutputBuffer(idx);
                        if (buf != null) {
                            byte[] d = new byte[info.size];
                            buf.position(info.offset);
                            buf.get(d);
                            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                if (csd0 == null) { csd0 = d; maybeConnect(); }
                            } else {
                                sendFrame(d);
                            }
                        }
                    }
                    enc.releaseOutputBuffer(idx, false);
                }
            }
        } catch (Exception e) {
            // 主动停止时 encoder/socket 被关掉会抛异常，这不是失败
            if (!stop) CastState.get().state = "失败: " + e.getMessage();
        } finally {
            releaseAll();
            CastState.get().running = false;
            finish();
        }
    }

    // ---------------- 旋转自适应 ----------------

    private void setupDisplayListener() {
        try {
            displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
            displayListener = new DisplayManager.DisplayListener() {
                public void onDisplayAdded(int id) { }
                public void onDisplayRemoved(int id) { }
                public void onDisplayChanged(int id) {
                    if (id != Display.DEFAULT_DISPLAY) return;
                    int[] sz = currentDisplaySize();
                    pendingW = sz[0];
                    pendingH = sz[1];
                    pendingDpi = sz[2];
                }
            };
            displayManager.registerDisplayListener(displayListener, new Handler(Looper.getMainLooper()));
        } catch (Throwable ignored) { }
    }

    /** 当前手机真实屏幕尺寸，按「最长边 ≤1920、保持偶数」缩放。 */
    private int[] currentDisplaySize() {
        DisplayMetrics dm = new DisplayMetrics();
        try {
            Display d = displayManager != null ? displayManager.getDisplay(Display.DEFAULT_DISPLAY) : null;
            if (d != null) d.getRealMetrics(dm);
        } catch (Throwable ignored) { }
        int sw = dm.widthPixels > 0 ? dm.widthPixels : 1080;
        int sh = dm.heightPixels > 0 ? dm.heightPixels : 1920;
        int longSide = Math.max(sw, sh);
        float k = longSide > 1920 ? 1920f / longSide : 1f;
        int w = Math.max(160, Math.round(sw * k));
        int h = Math.max(160, Math.round(sh * k));
        int baseDpi = dm.densityDpi > 0 ? dm.densityDpi : 320;
        int ndpi = Math.max(120, Math.round(baseDpi * k));
        return new int[]{w - (w % 2), h - (h % 2), ndpi};
    }

    /** 在 worker 线程里重建编码器与 VirtualDisplay（projection 复用）。返回新编码器。 */
    private MediaCodec rebuild(MediaCodec oldEnc, int w, int h, int ndpi) {
        pendingW = 0; pendingH = 0; pendingDpi = 0;
        vw = w; vh = h; dpi = ndpi;
        csd0 = null; csd1 = null;

        // 停旧编码器与旧虚拟屏（projection 不关，复用）
        if (oldEnc != null) { try { oldEnc.stop(); } catch (Exception ignored) { } try { oldEnc.release(); } catch (Exception ignored) { } }
        VirtualDisplay oldDisp = display;
        display = null;
        if (oldDisp != null) { try { oldDisp.release(); } catch (Exception ignored) { } }

        // 断掉接收端，等新尺寸重新握手
        closePeer();
        lastConnectTry = 0;

        try {
            MediaProjection mp = projection;
            if (mp == null) return null;
            MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", vw, vh);
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrateFor(vw, vh));
            fmt.setInteger(MediaFormat.KEY_FRAME_RATE, CAST_FPS);
            fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            MediaCodec enc = MediaCodec.createEncoderByType("video/avc");
            codec = enc;
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            display = mp.createVirtualDisplay("ef52cast", vw, vh, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
                            | DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC,
                    enc.createInputSurface(), null, null);
            enc.start();
            setRepeatPrevFrame(enc);
            CastState.get().state = "已旋转 → " + vw + "x" + vh;
            return enc;
        } catch (Exception e) {
            CastState.get().state = "旋转重建失败: " + e.getMessage();
            return null;
        }
    }

    // ---------------- 对端连接 ----------------

    private void maybeConnect() {
        long now = System.currentTimeMillis();
        if (now - lastConnectTry < 2500) return;
        lastConnectTry = now;
        if (csd0 == null) return; // 还没有 SPS/PPS，连上也解不了
        Socket s = null;
        try {
            s = new Socket();
            s.connect(new InetSocketAddress(host, PORT), 4000);
            s.setTcpNoDelay(true);
            OutputStream o = s.getOutputStream();
            String line = "EF52CAST 1 " + vw + " " + vh + " "
                    + b64(csd0) + " " + b64(csd1) + "\n";
            o.write(line.getBytes("UTF-8"));
            o.flush();
            peer = s;
            out = o;
            CastState.get().state = "投屏中 → " + host + ":" + PORT + "  " + vw + "x" + vh;
        } catch (Exception e) {
            closeQuietly(s);
            CastState.get().state = "连不上投影仪 " + host + ":" + PORT + "（" + e.getMessage() + "），2.5 秒后重试";
        }
    }

    private void sendFrame(byte[] d) {
        OutputStream o = out;
        if (o == null) return;
        try {
            ByteBuffer h = ByteBuffer.allocate(4);
            h.putInt(d.length);
            o.write(h.array());
            o.write(d);
            o.flush();
            CastState.get().frames++;
            CastState.get().sentBytes += d.length;
        } catch (Exception e) {
            // 对端没了：丢掉这条连接，下一轮重连
            closePeer();
            lastConnectTry = 0;
            CastState.get().state = "连接断开，重连中";
        }
    }

    private void closePeer() {
        OutputStream o = out;
        Socket s = peer;
        out = null;
        peer = null;
        if (o != null) { try { o.close(); } catch (Exception ignored) { } }
        if (s != null) { try { s.close(); } catch (Exception ignored) { } }
    }

    // ---------------- 收尾 ----------------

    private void shutdownService(String why) {
        if (!stop) {
            stop = true;
            CastState.get().state = why;
        }
        closePeer();
        // worker 还没起来（或已经结束）时这里兜底收尾
        if (!CastState.get().running) finish();
    }

    /** 只在主线程或 worker 的 finally 里调用；重复调用安全。 */
    private synchronized void releaseAll() {
        try {
            if (displayManager != null && displayListener != null) {
                displayManager.unregisterDisplayListener(displayListener);
            }
        } catch (Throwable ignored) { }
        displayManager = null;
        displayListener = null;
        MediaCodec enc = codec;
        codec = null;
        if (enc != null) {
            try { enc.stop(); } catch (Exception ignored) { }
            try { enc.release(); } catch (Exception ignored) { }
        }
        VirtualDisplay vd = display;
        display = null;
        if (vd != null) { try { vd.release(); } catch (Exception ignored) { } }
        MediaProjection mp = projection;
        projection = null;
        if (mp != null) {
            try { mp.unregisterCallback(projectionCb); } catch (Exception ignored) { }
            try { mp.stop(); } catch (Exception ignored) { }
        }
        closePeer();
    }

    private void finish() {
        try { stopForeground(true); } catch (Exception ignored) { }
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stop = true;
        closePeer();
        Thread w = worker;
        if (w != null && w != Thread.currentThread()) {
            try { w.join(700); } catch (InterruptedException ignored) { }
        }
        releaseAll();
        CastState.get().running = false;
        super.onDestroy();
    }

    // ---------------- 通知 ----------------

    private void foreground() {
        startForeground(0xEF52, buildNotification());
    }

    /** targetSdk 23 编译，通知渠道用反射建，老系统直接走无渠道构造。 */
    private Notification buildNotification() {
        Notification.Builder b = null;
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Class<?> chCls = Class.forName("android.app.NotificationChannel");
                Object ch = chCls.getConstructor(String.class, CharSequence.class, int.class)
                        .newInstance("ef52cast", (CharSequence) "EF52 投屏", 2);
                NotificationManager nm =
                        (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                nm.getClass().getMethod("createNotificationChannel", chCls).invoke(nm, ch);
                b = Notification.Builder.class.getConstructor(Context.class, String.class)
                        .newInstance(this, "ef52cast");
            } catch (Exception ignored) {
                b = null;
            }
        }
        if (b == null) b = new Notification.Builder(this);
        return b.setContentTitle("EF-52 投屏中")
                .setContentText(vw + "x" + vh + " → " + host)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true)
                .build();
    }

    // ---------------- 工具 ----------------

    /** 推流尺寸：不放大、保持偶数、最长边不超过 1920。 */
    private static int clampDim(int v) {
        int x = v > 1920 ? 1920 : (v < 160 ? 160 : v);
        return x - (x % 2);
    }

    private static int bitrateFor(int w, int h) {
        int longSide = Math.max(w, h);
        // 60fps 需要比 30fps 高约一倍的码率，否则会糊
        return longSide >= 1920 ? 12000000 : (longSide >= 1280 ? 8000000 : 5000000);
    }

    /** 让编码器在画面静止时也周期性重发上一帧：60fps 对应约 16.7ms，保证投屏始终 60Hz。 */
    private static void setRepeatPrevFrame(MediaCodec enc) {
        try {
            android.os.Bundle params = new android.os.Bundle();
            // MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER = "repeat-previous-frame-after"（API 26+）
            params.putInt("repeat-previous-frame-after", 1000000 / CAST_FPS); // 16666μs ≈ 60fps
            enc.setParameters(params);
        } catch (Throwable ignored) { }
    }

    private static byte[] bytes(ByteBuffer b) {
        if (b == null) return null;
        byte[] r = new byte[b.remaining()];
        b.get(r);
        return r;
    }

    private static String b64(byte[] b) {
        return b == null ? "-" : Base64.encodeToString(b, Base64.NO_WRAP);
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (Exception ignored) { }
    }
}
