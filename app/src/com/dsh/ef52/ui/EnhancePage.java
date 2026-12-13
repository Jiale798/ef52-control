package com.dsh.ef52.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.ef52.DisplayTuner;

/** 调机页：帧率、分辨率、画面旋转、内存。 */
public class EnhancePage implements Page {

    private final PageHost host;
    private Context c;
    private TextView result;
    private TextView adbState;
    private final StringBuilder history = new StringBuilder();

    public EnhancePage(PageHost h) { this.host = h; }

    public String key() { return "enhance"; }

    public String title() { return "增强"; }

    public void onShow() { refreshAdbState(); }

    public void onHide() { }

    public View build() {
        c = host.ctx();
        LinearLayout root = Ui.column(c);
        root.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), Ui.dp(c, 28));

        // ADB
        LinearLayout adb = Ui.card(c);
        adb.addView(Ui.section(c, "投影仪 ADB"));
        adbState = Ui.mono(c, "", Theme.LABEL);
        adbState.setPadding(0, 0, 0, Ui.dp(c, 6));
        adb.addView(adbState);
        refreshAdbState();

        LinearLayout adbRow = Ui.row(c);
        Button connect = Ui.secondary(c, "连接 ADB");
        connect.setOnClickListener(v -> adb("连接 ADB", r -> "已连接 " + r.target() + "\n" + r.exec("id").trim()));
        adbRow.addView(connect);
        Button info = Ui.secondary(c, "设备信息");
        info.setOnClickListener(v -> adb("设备信息", r -> {
            String model = r.exec("getprop ro.product.model").trim();
            String ver = r.exec("getprop ro.build.version.release").trim();
            String size = r.exec("wm size").trim().replace('\n', ' ');
            String den = r.exec("wm density").trim().replace('\n', ' ');
            return model + " · Android " + ver + "\n" + size + "\n" + den;
        }));
        adbRow.addView(info);
        adb.addView(adbRow);
        root.addView(adb);

        // 帧率
        LinearLayout fps = Ui.card(c);
        fps.addView(Ui.section(c, "帧率"));
        TextView fpsNow = Ui.mono(c, "面板只有 50 / 60 两个模式", Theme.LABEL);
        fps.addView(fpsNow);
        LinearLayout fpsRow = Ui.row(c);
        for (int i = 0; i < DisplayTuner.FPS_LIST.length; i++) {
            final int v = DisplayTuner.FPS_LIST[i];
            Button b = Ui.chip(c, v + " Hz");
            b.setOnClickListener(x -> adb("帧率 " + v + " Hz",
                    r -> DisplayTuner.setFps(r, v)));
            fpsRow.addView(b);
        }
        Button autoFps = Ui.chip(c, "自动");
        autoFps.setOnClickListener(v -> adb("恢复自适应帧率", r -> DisplayTuner.resetFps(r)));
        fpsRow.addView(autoFps);
        fps.addView(fpsRow);
        root.addView(fps);

        // 分辨率
        LinearLayout res = Ui.card(c);
        res.addView(Ui.section(c, "逻辑分辨率"));
        TextView resNow = Ui.mono(c, "物理 3840x2160，wm size 只改渲染分辨率", Theme.LABEL);
        res.addView(resNow);
        LinearLayout resRow = Ui.row(c);
        for (int i = 0; i < DisplayTuner.RES_LIST.length; i++) {
            final int[] v = DisplayTuner.RES_LIST[i];
            final String label = DisplayTuner.RES_LABEL[i];
            Button b = Ui.chip(c, label);
            b.setOnClickListener(x -> adb("分辨率 " + label, r -> DisplayTuner.setRes(r, v[0], v[1], v[2])));
            resRow.addView(b);
        }
        res.addView(resRow);
        Button restore = Ui.secondary(c, "恢复出厂 1080p");
        restore.setOnClickListener(v -> adb("恢复出厂分辨率", r -> DisplayTuner.resetRes(r)));
        Ui.fullWidth(restore);
        res.addView(restore);
        root.addView(res);

        // 画面旋转：0°/180° 正常可用；90°/270° 因光机固定横屏会拉伸变形，仅调试用
        LinearLayout rot = Ui.card(c);
        rot.addView(Ui.section(c, "画面旋转"));
        TextView rotNow = Ui.mono(c, "0° 正常 · 180° 吊装倒挂 · 90°/270° 调试用", Theme.LABEL);
        rot.addView(rotNow);
        LinearLayout rotRow = Ui.row(c);
        int[] rots = {0, 1, 2, 3};
        String[] rnames = {"0°", "90°", "180°", "270°"};
        for (int i = 0; i < rots.length; i++) {
            final int rv = rots[i];
            final String rname = rnames[i];
            Button b = Ui.chip(c, rname);
            b.setOnClickListener(x -> adb("旋转 " + rname, r -> DisplayTuner.setRotation(r, rv)));
            rotRow.addView(b);
        }
        rot.addView(rotRow);
        TextView rotTip = Ui.hint(c,
                "180° 用于吊装倒挂；0° 恢复正常。\n"
                        + "90°/270° 会因光机固定横屏而拉伸变形，本机无法等比例，仅调试用。\n"
                        + "投竖屏内容请用「投屏」页（接收端会等比缩放居中）。");
        rotTip.setTextSize(Theme.LABEL);
        rot.addView(rotTip);
        root.addView(rot);

        // 内存
        LinearLayout mem = Ui.card(c);
        mem.addView(Ui.section(c, "内存"));
        Button clean = Ui.primary(c, "一键清理内存");
        clean.setOnClickListener(v -> new android.app.AlertDialog.Builder(host.activity())
                .setTitle("一键清理内存？")
                .setMessage("会结束投影仪所有后台应用并回收缓存，前台播放可能中断。确定？")
                .setNegativeButton("取消", null)
                .setPositiveButton("清理", (d, w) -> adb("一键清理内存", r -> DisplayTuner.cleanMem(r)))
                .show());
        mem.addView(clean);

        LinearLayout memRow = Ui.row(c);
        Button memNow = Ui.secondary(c, "看内存占用");
        memNow.setOnClickListener(v -> adb("读内存", r -> DisplayTuner.memInfo(r)));
        memRow.addView(memNow);
        final EditText pkg = Ui.input(c, "包名，如 com.cibn.tv", android.text.InputType.TYPE_CLASS_TEXT);
        memRow.addView(pkg);
        mem.addView(memRow);

        Button kill = Ui.secondary(c, "强制停止该应用");
        kill.setOnClickListener(v -> {
            String p = pkg.getText().toString().trim();
            if (p.length() == 0) { host.toast("先填包名"); return; }
            adb("停止 " + p, r -> DisplayTuner.killPackage(r, p));
        });
        Ui.fullWidth(kill);
        mem.addView(kill);
        root.addView(mem);

        // 结果
        LinearLayout outCard = Ui.card(c);
        outCard.addView(Ui.section(c, "输出"));
        ScrollView sc = new ScrollView(c);
        sc.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 140)));
        result = Ui.mono(c, "结果会显示在这里。", Theme.MONO);
        result.setTextColor(Theme.ON_SURFACE);
        sc.addView(result);
        outCard.addView(sc);
        root.addView(outCard);
        return root;
    }

    // ---------------- 内部 ----------------

    private void refreshAdbState() {
        if (adbState == null) return;
        boolean on = host.hasAdb();
        adbState.setText(on ? "已连接 " + host.adb().target() : "未连接（5555，需投影仪已授权本机公钥）");
        adbState.setTextColor(on ? Theme.SUCCESS : Theme.ON_SURFACE_FAINT);
    }

    private interface AdbCall {
        String run(com.dsh.ef52.Remote r) throws Exception;
    }

    private void adb(String label, AdbCall call) {
        if (result != null) result.setText("执行中：" + label + " …");
        host.runAdb(label, call::run, (l, text, ok) -> {
            history.append(ok ? "✓ " : "✗ ").append(l).append('\n').append(text).append("\n\n");
            if (history.length() > 6000) history.delete(0, history.length() - 4000);
            if (result != null) {
                result.setText(history);
                result.setTextColor(ok ? Theme.ON_SURFACE : Theme.ERROR);
            }
            refreshAdbState();
        });
    }
}
