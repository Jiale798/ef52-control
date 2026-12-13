package com.dsh.cursor;

import android.app.Service;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * 在投影画面上画一个鼠标指针（叠加层），位置由手机端通过 TCP 7777 推送。
 * 协议：每行 "x y"，或 "hide" / "show"。
 */
public class CursorService extends Service {

    public static final int PORT = 7777;
    private static final String TAG = "EF52Cursor";

    private WindowManager wm;
    private CursorView cursor;
    private WindowManager.LayoutParams lp;
    private volatile boolean running = true;
    private int sw = 1920, sh = 1080;

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        sw = dm.widthPixels;
        sh = dm.heightPixels;

        cursor = new CursorView();
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        int type = Build.VERSION.SDK_INT >= 26
                ? 2038 /* TYPE_APPLICATION_OVERLAY */
                : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT;
        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type, flags, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = sw / 2;
        lp.y = sh / 2;
        try {
            wm.addView(cursor, lp);
            Log.i(TAG, "cursor overlay added");
        } catch (Exception e) {
            Log.e(TAG, "addView failed: " + e);
        }
        new Thread(new Runnable() {
            public void run() { serve(); }
        }).start();
    }

    private void serve() {
        ServerSocket ss = null;
        try {
            ss = new ServerSocket(PORT);
            Log.i(TAG, "listening " + PORT);
            while (running) {
                final Socket s = ss.accept();
                new Thread(new Runnable() {
                    public void run() {
                        try {
                            BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                            String line;
                            while ((line = br.readLine()) != null) {
                                handle(line.trim());
                            }
                            s.close();
                        } catch (Exception e) {
                            Log.w(TAG, "client: " + e);
                        }
                    }
                }).start();
            }
        } catch (Exception e) {
            Log.e(TAG, "server: " + e);
        } finally {
            try { if (ss != null) ss.close(); } catch (Exception ignored) { }
        }
    }

    private void handle(final String line) {
        if (line.length() == 0) return;
        Log.i(TAG, "cmd " + line);
        if (line.equals("hide") || line.equals("show")) {
            final int v = line.equals("show") ? View.VISIBLE : View.GONE;
            cursor.post(new Runnable() {
                public void run() { cursor.setVisibility(v); }
            });
            return;
        }
        String[] p = line.split(" ");
        if (p.length < 2) return;
        try {
            final int x = Integer.parseInt(p[0]);
            final int y = Integer.parseInt(p[1]);
            cursor.post(new Runnable() {
                public void run() {
                    lp.x = Math.max(0, Math.min(sw - 1, x));
                    lp.y = Math.max(0, Math.min(sh - 1, y));
                    try { wm.updateViewLayout(cursor, lp); } catch (Exception ignored) { }
                }
            });
        } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        try { if (cursor != null) wm.removeView(cursor); } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    /** 白色箭头 + 黑色描边，热点在左上角。 */
    class CursorView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final float d = getResources().getDisplayMetrics().density;

        CursorView() {
            super(CursorService.this);
            fill.setColor(Color.WHITE);
            fill.setStyle(Paint.Style.FILL);
            stroke.setColor(Color.BLACK);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2 * d);
            float w = 18 * d, h = 26 * d;
            path.moveTo(0, 0);
            path.lineTo(0, h);
            path.lineTo(w * 0.42f, h * 0.74f);
            path.lineTo(w * 0.72f, h * 1.05f);
            path.lineTo(w * 0.92f, h * 0.95f);
            path.lineTo(w * 0.62f, h * 0.64f);
            path.lineTo(w, h * 0.62f);
            path.close();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension((int) (20 * d), (int) (30 * d));
        }

        @Override
        protected void onDraw(Canvas cv) {
            cv.drawPath(path, fill);
            cv.drawPath(path, stroke);
        }
    }
}
