package com.dsh.receiver;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 投影仪端投屏接收器：黑底 + 按视频比例居中的 SurfaceView，启动即监听 9999。
 * 手机端 EF52-Control 点「一键投屏」会通过 ADB am start 拉起这个界面。
 */
public class MainActivity extends Activity implements SurfaceHolder.Callback {

    private CastServer server;
    private final Runnable hideHud = new Runnable() {
        public void run() { if (hud != null) hud.setVisibility(View.GONE); }
    };
    private SurfaceView view;
    private FrameLayout root;
    private TextView hud;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setImmersive();

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        view = new SurfaceView(this);
        view.getHolder().addCallback(this);
        root.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        hud = new TextView(this);
        hud.setTextColor(Color.parseColor("#AAFFFFFF"));
        hud.setTextSize(12);
        hud.setPadding(24, 18, 24, 18);
        hud.setText("EF52 投屏接收 · 等待手机连接 9999");
        root.addView(hud, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);

        server = new CastServer(new CastServer.Listener() {
            public void onState(final String text) {
                Log.i("EF52RX", text);
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (hud == null) return;
                        hud.setText(text);
                        hud.setVisibility(View.VISIBLE);
                        // 投屏稳定后把提示收掉，别挡画面
                        hud.removeCallbacks(hideHud);
                        if (text.startsWith("投屏中")) hud.postDelayed(hideHud, 3000);
                    }
                });
            }

            public void onVideoSize(final int w, final int h) {
                runOnUiThread(new Runnable() {
                    public void run() { applyAspect(w, h); }
                });
            }
        });
        server.start();
    }

    /** 按视频宽高比等比缩放并居中，避免竖屏手机被拉伸成横屏。
     *  用 getRealMetrics 取物理面板尺寸（不受投影仪本机 user_rotation 影响）。 */
    private void applyAspect(int vw, int vh) {
        if (vw <= 0 || vh <= 0 || view == null) return;
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        int sw = dm.widthPixels;
        int sh = dm.heightPixels;
        float scale = Math.min((float) sw / vw, (float) sh / vh);
        int w = Math.max(1, Math.round(vw * scale));
        int h = Math.max(1, Math.round(vh * scale));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.gravity = Gravity.CENTER;
        view.setLayoutParams(lp);
        Log.i("EF52RX", "surface " + w + "x" + h + " for video " + vw + "x" + vh);
    }

    @Override
    public void surfaceCreated(SurfaceHolder h) {
        server.setSurface(h.getSurface());
    }

    @Override
    public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }

    @Override
    public void surfaceDestroyed(SurfaceHolder h) {
        server.setSurface(null);
    }

    private void setImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    protected void onDestroy() {
        if (server != null) server.stop();
        super.onDestroy();
    }
}
