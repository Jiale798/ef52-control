package com.dsh.ef52.ui;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.ef52.ShizukuRunner;

/** 工具页：精简 / 回滚 / 清理缓存 / 自定义命令。 */
public class ToolsPage implements Page {

    /**
     * 可安全禁用的 16 个包。
     * com.sdmc.tms 被单独拿掉了：它里面的 GlobelKeyReceiver 监听
     * android.intent.action.GLOBAL_BUTTON，遥控器的设置键和待机唤醒都走它，
     * 禁掉之后遥控器按什么都没反应（实测）。
     */
    private static final String PKGS =
            "com.ktcp.autoupgrade com.epson.projector.product.app.update "
                    + "com.epson.spaces.updateservice com.epson.projector.product.app.mjcdemo "
                    + "com.epson.projector.product.app.decorationframe "
                    + "com.epson.projector.product.app.regulatorylabels "
                    + "com.epson.projector.product.app.visualization com.ktcp.aiagent "
                    + "com.audiocn.karaoke.micmanager fusion.android.tv.demo "
                    + "com.example.mviewscowatching tv.newtv.loginservice com.cibn.tv "
                    + "com.espon.spaces.musicplayer com.starcor.mango "
                    + "com.epson.projector.product.app.factory";

    /** 回滚时连 sdmc.tms 一起恢复，防止之前误禁。 */
    private static final String ROLLBACK_PKGS = PKGS + " com.sdmc.tms";

    private static final String DEBLOAT_CMD =
            "for p in " + PKGS + "; do pm disable-user --user 0 $p; done; "
                    + "settings put global window_animation_scale 0; "
                    + "settings put global transition_animation_scale 0; "
                    + "settings put global animator_duration_scale 0; "
                    + "echo 已禁用: $(pm list packages -d | wc -l) 个";

    private static final String CLEAN_CMD =
            "pm trim-caches 100G; "
                    + "rm -rf /sdcard/Android/data/com.cibn.tv/cache/* "
                    + "/sdcard/Android/data/com.starcor.mango/cache/* "
                    + "/sdcard/Android/data/com.ktcp.aiagent/cache/* "
                    + "/sdcard/ktcp_video/cache/* /sdcard/ktcp_video/dailylog/* "
                    + "/sdcard/tad/.spi/* /sdcard/tad/.spv/*; "
                    + "logcat -c; df -h /data";

    private static final String ROLLBACK_CMD =
            "for p in " + ROLLBACK_PKGS + "; do pm enable --user 0 $p; done; "
                    + "settings put global window_animation_scale 1; "
                    + "settings put global transition_animation_scale 1; "
                    + "settings put global animator_duration_scale 1; "
                    + "echo 已恢复";

    private final PageHost host;
    private Context c;
    private TextView result;
    private TextView shizukuState;

    public ToolsPage(PageHost h) { this.host = h; }

    public String key() { return "tools"; }

    public String title() { return "工具"; }

    public void onShow() {
        if (shizukuState != null) {
            shizukuState.setText(ShizukuRunner.state());
            shizukuState.setTextColor(ShizukuRunner.available() ? Theme.SUCCESS : Theme.ON_SURFACE_FAINT);
        }
    }

    public void onHide() { }

    public View build() {
        c = host.ctx();
        LinearLayout root = Ui.column(c);
        root.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), Ui.dp(c, 28));

        LinearLayout danger = Ui.card(c);
        danger.addView(Ui.section(c, "投影仪精简（走 ADB）"));
        TextView warn = Ui.hint(c, "会禁用 16 个预装包并关动画，可回滚。\n"
                + "com.sdmc.tms 已从清单移除：它处理遥控器全局按键，禁了会导致设置键和唤醒失效。");
        warn.setTextSize(Theme.LABEL);
        danger.addView(warn);

        final int pkgCount = PKGS.trim().split("\\s+").length;
        Button debloat = Ui.danger(c, "一键精简 " + pkgCount + " 项");
        debloat.setOnClickListener(v -> confirm("一键精简 " + pkgCount + " 项",
                "会禁用 " + pkgCount + " 个预装包（OTA / 升级 / AI 助手 / 内容推荐等），并关闭三项动画。",
                DEBLOAT_CMD));
        Ui.fullWidth(debloat);
        danger.addView(debloat);

        Button rollback = Ui.secondary(c, "一键回滚");
        rollback.setOnClickListener(v -> confirm("一键回滚",
                "会重新启用 17 个应用（含遥控器服务 com.sdmc.tms），并恢复三项动画。确定回滚？",
                ROLLBACK_CMD));
        Ui.fullWidth(rollback);
        danger.addView(rollback);

        Button clean = Ui.secondary(c, "清理缓存");
        clean.setOnClickListener(v -> confirm("清理缓存",
                "清空已禁用应用的缓存、日志与桌面推荐图，并调用 pm trim-caches。",
                CLEAN_CMD));
        Ui.fullWidth(clean);
        danger.addView(clean);
        root.addView(danger);

        LinearLayout custom = Ui.card(c);
        custom.addView(Ui.section(c, "自定义命令"));
        final EditText input = Ui.input(c, "如 pm list packages -d", android.text.InputType.TYPE_CLASS_TEXT);
        custom.addView(input);
        Button run = Ui.secondary(c, "执行");
        run.setOnClickListener(v -> {
            String cmd = input.getText().toString().trim();
            if (cmd.length() == 0) { host.toast("命令为空"); return; }
            run("自定义: " + cmd, cmd);
        });
        Ui.fullWidth(run);
        custom.addView(run);
        root.addView(custom);

        LinearLayout shizuku = Ui.card(c);
        shizuku.addView(Ui.section(c, "Shizuku（手机本机）"));
        shizukuState = Ui.mono(c, ShizukuRunner.state(), Theme.LABEL);
        shizuku.addView(shizukuState);
        LinearLayout sr = Ui.row(c);
        Button auth = Ui.secondary(c, "请求授权");
        auth.setOnClickListener(v -> {
            if (!ShizukuRunner.available()) { host.toast("先安装并启动 Shizuku"); return; }
            ShizukuRunner.request();
            host.toast("在 Shizuku 弹窗里点允许");
        });
        sr.addView(auth);
        Button uid = Ui.secondary(c, "看 uid");
        uid.setOnClickListener(v -> adb("Shizuku uid", r -> "uid=" + ShizukuRunner.uid()));
        sr.addView(uid);
        shizuku.addView(sr);
        root.addView(shizuku);

        LinearLayout out = Ui.card(c);
        out.addView(Ui.section(c, "输出"));
        result = Ui.mono(c, "命令输出会显示在这里。", Theme.MONO);
        result.setTextColor(Theme.ON_SURFACE);
        out.addView(result);
        root.addView(out);

        LinearLayout about = Ui.card(c);
        about.addView(Ui.section(c, "关于"));
        TextView a = Ui.mono(c,
                "EF-52 控制台 v1.3\n"
                        + "目标：EPSON HB76 / Android 13 / 4K 面板\n"
                        + "pjctl：POST /api/pjctl（Digest）\n"
                        + "构建：aapt + d8 + apksigner，无第三方依赖", Theme.LABEL);
        a.setTextColor(Theme.ON_SURFACE_VARIANT);
        about.addView(a);
        root.addView(about);
        return root;
    }

    private void confirm(String title, String msg, String cmd) {
        new android.app.AlertDialog.Builder(host.activity())
                .setTitle(title)
                .setMessage(msg)
                .setNegativeButton("取消", null)
                .setPositiveButton("执行", (d, w) -> run(title, cmd))
                .show();
    }

    private void run(String label, String cmd) {
        adb(label, r -> r.exec(cmd));
    }

    private interface AdbCall {
        String run(com.dsh.ef52.Remote r) throws Exception;
    }

    private void adb(String label, AdbCall call) {
        if (result != null) result.setText("执行中：" + label + " …");
        host.runAdb(label, call::run, (l, text, ok) -> {
            if (result != null) {
                result.setText((ok ? "✓ " : "✗ ") + l + "\n" + text);
                result.setTextColor(ok ? Theme.ON_SURFACE : Theme.ERROR);
            }
        });
    }
}
