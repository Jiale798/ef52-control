package com.dsh.ef52.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 投屏页：手机屏幕推到投影仪。 */
public class CastPage implements Page {

    private final PageHost host;
    private Context c;
    private TextView status;
    private Button startBtn;
    private final Handler ui = new Handler(Looper.getMainLooper());
    /** 点投屏后，在授权+启动完成前持续刷新的截止时间戳。 */
    private long waitUntil;
    private final Runnable ticker = new Runnable() {
        public void run() {
            refresh();
            if (host.casting()) {
                ui.postDelayed(this, 1000); // 投屏中：每秒刷新
            } else if (System.currentTimeMillis() < waitUntil) {
                ui.postDelayed(this, 400);  // 等授权/启动：短间隔持续刷新
            }
        }
    };

    public CastPage(PageHost h) { this.host = h; }

    public String key() { return "cast"; }

    public String title() { return "投屏"; }

    public void onShow() {
        refresh();
        ui.removeCallbacks(ticker);
        if (host.casting()) ui.postDelayed(ticker, 1000);
    }

    public void onHide() { ui.removeCallbacks(ticker); }

    public View build() {
        c = host.ctx();
        LinearLayout root = Ui.column(c);
        root.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), Ui.dp(c, 28));

        LinearLayout card = Ui.card(c);
        card.addView(Ui.section(c, "手机投屏"));

        LinearLayout stateRow = Ui.row(c);
        stateRow.addView(Ui.statusChip(c, "TCP 9999", Theme.PRIMARY));
        card.addView(stateRow);

        startBtn = Ui.primary(c, "一键投屏");
        startBtn.setOnClickListener(v -> {
            if (host.casting()) { host.toast("已经在投屏了"); return; }
            host.startCast();
            refresh();
            // 授权弹窗要用户点允许，投屏状态要等启动后才变；这里持续刷新 20 秒兜底
            ui.removeCallbacks(ticker);
            waitUntil = System.currentTimeMillis() + 20000;
            ui.postDelayed(ticker, 400);
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, 48));
        blp.topMargin = Ui.dp(c, 10);
        startBtn.setLayoutParams(blp);
        card.addView(startBtn);

        LinearLayout btns = Ui.row(c);
        Button stop = Ui.secondary(c, "停止投屏");
        stop.setOnClickListener(v -> { host.stopCast(); refresh(); });
        btns.addView(stop);
        Button sys = Ui.secondary(c, "系统无线投屏");
        sys.setOnClickListener(v -> {
            try {
                host.activity().startActivity(new Intent("android.settings.CAST_SETTINGS"));
            } catch (Exception e) {
                host.toast("本机没有独立的无线投屏设置页");
            }
        });
        btns.addView(sys);
        card.addView(btns);

        status = Ui.mono(c, "", Theme.BODY_SMALL);
        status.setTextColor(Theme.ON_SURFACE);
        status.setPadding(0, Ui.dp(c, 10), 0, 0);
        card.addView(status);
        root.addView(card);

        LinearLayout tips = Ui.card(c);
        tips.addView(Ui.section(c, "说明"));
        TextView t = Ui.mono(c,
                "· 抓屏 → H.264 → TCP 9999 → 投影仪全屏解码\n"
                        + "· 尺寸按手机屏幕比例推流，投影仪等比显示\n"
                        + "· 720p~1080p / 60fps / 5~12 Mbps，局域网直连\n"
                        + "· 流畅 60fps 需投影仪显示在 60Hz 模式（工具→帧率）\n"
                        + "· 停止投屏请回到本页点「停止投屏」", Theme.LABEL);
        t.setTextColor(Theme.ON_SURFACE_VARIANT);
        tips.addView(t);
        root.addView(tips);
        return root;
    }

    private void refresh() {
        if (status == null) return;
        boolean on = host.casting();
        status.setText(host.castStatusText());
        if (startBtn != null) {
            startBtn.setEnabled(!on);
            startBtn.setText(on ? "投屏中…" : "一键投屏");
        }
    }
}
