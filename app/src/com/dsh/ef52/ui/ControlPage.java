package com.dsh.ef52.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.dsh.ef52.AutoKeystone;
import com.dsh.ef52.MouseController;
import com.dsh.ef52.TouchpadView;

/** 控制页：触控板、遥控按键、画面、对焦、校正、氛围灯。 */
public class ControlPage implements Page {

    private final PageHost host;
    private Context c;
    private TouchpadView pad;
    private Button mouseBtn;
    private TextView posLabel;
    private LinearLayout groupRemote, groupPicture, groupCalib;
    private Button segRemote, segPicture, segCalib;
    private boolean autoMouseTried;

    public ControlPage(PageHost h) { this.host = h; }

    public String key() { return "control"; }

    public String title() { return "控制"; }

    public void onShow() {
        if (pad != null) {
            pad.setMouseMode(host.mouse().isOn());
            pad.setHint(host.mouse().isOn() ? host.mouse().posText() : "");
        }
        refreshMouseUi();
        // 首次进页面且已连上投影仪：默认把鼠标模式打开
        if (!autoMouseTried && host.hasPj() && !host.mouse().isOn()) {
            autoMouseTried = true;
            {
                host.toggleMouseMode(new PageHost.ResultSink() {
                    public void onResult(String label, String text, boolean ok) {
                        refreshMouseUi();
                        if (posLabel != null) posLabel.setText(text);
                    }
                });
            }
        }
    }

    public void onHide() { }

    public View build() {
        c = host.ctx();
        LinearLayout root = Ui.column(c);
        root.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), Ui.dp(c, 28));
        root.addView(padCard());
        root.addView(segmentCard());

        groupRemote = Ui.column(c);
        groupRemote.addView(mediaCard());
        root.addView(groupRemote);

        groupPicture = Ui.column(c);
        groupPicture.addView(lightCard());
        groupPicture.addView(focusCard());
        groupPicture.addView(pictureCard());
        groupPicture.addView(ambientCard());
        root.addView(groupPicture);

        groupCalib = Ui.column(c);
        groupCalib.addView(autoKeystoneCard());
        groupCalib.addView(keystoneCard());
        root.addView(groupCalib);

        showGroup(0);
        return root;
    }

    // ---------------- 触控板 ----------------

    private View padCard() {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.section(c, "触控板"));

        LinearLayout head = Ui.row(c);
        mouseBtn = Ui.chip(c, host.mouse().isOn() ? "鼠标模式 开" : "鼠标模式 关");
        mouseBtn.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.dp(c, Theme.CHIP_H), 1.1f));
        mouseBtn.setOnClickListener(v -> host.toggleMouseMode(new PageHost.ResultSink() {
            public void onResult(String label, String text, boolean ok) {
                refreshMouseUi();
                if (posLabel != null) posLabel.setText(text);
            }
        }));
        Ui.chipSelected(mouseBtn, host.mouse().isOn());
        head.addView(mouseBtn);

        Button center = Ui.textButton(c, "指针归中");
        center.setOnClickListener(v -> {
            if (!host.mouse().isOn()) { host.toast("先开鼠标模式"); return; }
            host.mouse().center();
            if (posLabel != null) posLabel.setText(host.mouse().posText());
        });
        head.addView(center);
        card.addView(head);

        posLabel = Ui.mono(c, host.mouse().isOn() ? host.mouse().posText() : "指针未开启", Theme.LABEL);
        posLabel.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 6));
        card.addView(posLabel);

        // 触控板 + 右侧竖排滚轮
        LinearLayout padRow = Ui.row(c);
        padRow.setGravity(android.view.Gravity.TOP);

        pad = new TouchpadView(c);
        pad.setMouseMode(host.mouse().isOn());
        pad.setListener((code, label) ->
                host.runPj("触控 " + label, "NOTIFY_KEYEVENT", String.valueOf(code)));
        pad.setMouseListener(new TouchpadView.MouseListener() {
            public void onMove(float dx, float dy) {
                host.mouse().moveBy(dx, dy, 1.6f);
                if (posLabel != null) posLabel.setText(host.mouse().posText());
            }
            public void onTap() { host.mouse().click(); }
            public void onDoubleTap() { host.mouse().doubleClick(); }
            public void onLongPress() { host.mouse().longPress(); }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, Ui.dp(c, 188), 1f);
        plp.rightMargin = Ui.dp(c, 8);
        padRow.addView(pad, plp);

        LinearLayout wheels = Ui.column(c);
        Button up = wheelBtn("↑", -3);
        Button down = wheelBtn("↓", 3);
        wheels.addView(up, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        wheels.addView(down, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        padRow.addView(wheels, new LinearLayout.LayoutParams(
                Ui.dp(c, 76), Ui.dp(c, 188)));
        card.addView(padRow);

        // 触控板右下端：返回 / 确定（按键模式下触控板滑动=方向，这里补两个高频键）
        LinearLayout nav = Ui.row(c);
        nav.setGravity(android.view.Gravity.END);
        nav.addView(navKey("返回", 4));
        nav.addView(navKey("确定", 23));
        card.addView(nav);

        return card;
    }

    private Button navKey(String label, int code) {
        Button b = Ui.secondary(c, label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(c, 76), Ui.dp(c, Theme.DPAD_KEY));
        lp.setMargins(Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3));
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> host.runPj("按键 " + label, "NOTIFY_KEYEVENT", String.valueOf(code)));
        return b;
    }

    private Button wheelBtn(String label, final int dy) {
        Button b = Ui.secondary(c, label);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        b.setOnClickListener(v -> scroll(dy));
        return b;
    }

    private void refreshMouseUi() {
        boolean on = host.mouse().isOn();
        if (mouseBtn != null) {
            mouseBtn.setText(on ? "鼠标模式 开" : "鼠标模式 关");
            Ui.chipSelected(mouseBtn, on);
        }
        if (pad != null) pad.setMouseMode(on);
        if (posLabel != null && !on) posLabel.setText("指针未开启");
    }

    private void scroll(int dy) {
        if (!host.mouse().isOn()) { host.toast("先开鼠标模式"); return; }
        host.mouse().scroll(dy);
    }

    // ---------------- 分段 ----------------

    private View segmentCard() {
        LinearLayout seg = Ui.row(c);
        seg.setPadding(0, Ui.dp(c, 2), 0, Ui.dp(c, 6));
        segRemote = Ui.chip(c, "遥控");
        segRemote.setOnClickListener(v -> showGroup(0));
        seg.addView(segRemote);
        segPicture = Ui.chip(c, "画面");
        segPicture.setOnClickListener(v -> showGroup(1));
        seg.addView(segPicture);
        segCalib = Ui.chip(c, "校正");
        segCalib.setOnClickListener(v -> showGroup(2));
        seg.addView(segCalib);
        return seg;
    }

    private void showGroup(int which) {
        if (groupRemote == null) return;
        groupRemote.setVisibility(which == 0 ? View.VISIBLE : View.GONE);
        groupPicture.setVisibility(which == 1 ? View.VISIBLE : View.GONE);
        groupCalib.setVisibility(which == 2 ? View.VISIBLE : View.GONE);
        Ui.chipSelected(segRemote, which == 0);
        Ui.chipSelected(segPicture, which == 1);
        Ui.chipSelected(segCalib, which == 2);
    }

    // ---------------- 遥控 ----------------

    // ---------------- 梯形校正（自动，原工具页） ----------------

    private View autoKeystoneCard() {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.section(c, "梯形校正（自动）"));
        final TextView kState = Ui.mono(c, "点「一键自动梯形校正」自动调平", Theme.LABEL);
        kState.setTextColor(Theme.ON_SURFACE_VARIANT);
        card.addView(kState);

        Button auto = Ui.primary(c, "一键自动梯形校正");
        Ui.fullWidth(auto);
        auto.setOnClickListener(v -> {
            if (!host.hasPj()) { host.toast("先连接投影仪"); return; }
            kState.setText("正在执行自动校正…");
            host.runPjTask("自动梯形校正", pc -> {
                String sn = pc.call("CONFIG_GET_PJ_SNO", "1");
                String r = com.dsh.ef52.MiniAppClient.autoKeystone(pc.getHost(), sn);
                Thread.sleep(1800); // 等光机把梯形调完
                String qc;
                try { qc = pc.call("CONFIG_GET_QC", null); } catch (Exception e) { qc = "读不到"; }
                return r + "\n校正值：" + qc;
            }, (l, text, ok) -> {
                kState.setText(text);
                kState.setTextColor(ok ? Theme.SUCCESS : Theme.ERROR);
            });
        });
        card.addView(auto);

        LinearLayout zoomRow = Ui.row(c);
        Button zoomIn = Ui.secondary(c, "变焦放大");
        zoomIn.setOnClickListener(v -> opticalZoom(22, "放大"));
        zoomRow.addView(zoomIn);
        Button zoomOut = Ui.secondary(c, "变焦缩小");
        zoomOut.setOnClickListener(v -> opticalZoom(21, "缩小"));
        zoomRow.addView(zoomOut);
        card.addView(zoomRow);

        Button zoomExit = Ui.textButton(c, "退出变焦界面");
        zoomExit.setOnClickListener(v -> host.runAdb("退出变焦", r -> {
            r.exec("input keyevent 4; input keyevent 3");
            return "已退出变焦界面";
        }, (l, text, ok) -> { }));
        card.addView(zoomExit);

        Button read = Ui.secondary(c, "读校正状态");
        read.setOnClickListener(v -> {
            if (!host.hasPj()) { host.toast("先连接投影仪"); return; }
            host.runPjTask("读校正状态", AutoKeystone::read, (l, text, ok) -> {
                kState.setText(text);
                kState.setTextColor(ok ? Theme.ON_SURFACE : Theme.ERROR);
            });
        });
        Ui.fullWidth(read);
        card.addView(read);

        TextView kTip = Ui.hint(c,
                "一键校正走投影仪 7272 通道。画面大小用「变焦放大 / 缩小」调（光学变焦），调完点「退出变焦界面」。");
        kTip.setTextSize(Theme.LABEL);
        card.addView(kTip);
        return card;
    }

    /** 光学变焦：打开投影仪变焦界面，用左右方向键放大/缩小。 */
    private void opticalZoom(final int keycode, final String dir) {
        host.runAdb("光学变焦" + dir, r -> {
            r.exec("am start -n com.epson.projector.product.app.zoomshift/.ZoomActivity");
            Thread.sleep(700); // 等变焦界面起来
            for (int i = 0; i < 3; i++) {
                r.exec("input keyevent " + keycode);
                Thread.sleep(180);
            }
            return "已" + dir + " 3 步。画面合适后点「退出变焦界面」回到桌面。";
        }, (l, text, ok) -> { if (!ok) host.toast(text); });
    }

    private Button key(String label, int code, float weight) {
        return key(label, code, weight, Theme.DPAD_KEY);
    }

    private Button key(String label, int code, float weight, int height) {
        Button b = Ui.secondary(c, label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(c, height), weight);
        lp.setMargins(Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3));
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> host.runPj("按键 " + label, "NOTIFY_KEYEVENT", String.valueOf(code)));
        return b;
    }

    private void confirmPower() {
        new android.app.AlertDialog.Builder(host.activity())
                .setTitle("投影仪进入待机？")
                .setMessage("会关闭投影画面；激光光源关机后风扇仍要散热 10 秒左右，确定？")
                .setNegativeButton("取消", null)
                .setPositiveButton("进入待机", (d, w) -> host.runPj("电源/待机", "NOTIFY_KEYEVENT", "26"))
                .show();
    }

    // ---------------- 音量 / 播放 ----------------

    private View mediaCard() {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.section(c, "音量 / 播放"));

        LinearLayout r1 = Ui.row(c);
        r1.addView(key("音量 −", 25, 1f));
        r1.addView(key("音量 +", 24, 1f));
        r1.addView(key("声音静音", 164, 1f));
        card.addView(r1);

        Button power = Ui.secondary(c, "电源 / 待机");
        Ui.fullWidth(power);
        power.setOnClickListener(v -> confirmPower());
        card.addView(power);

        LinearLayout r2 = Ui.row(c);
        r2.addView(key("上一首", 88, 1f));
        r2.addView(key("播放 / 暂停", 85, 1.4f));
        r2.addView(key("下一首", 87, 1f));
        card.addView(r2);
        return card;
    }

    // ---------------- 亮度 ----------------

    private View lightCard() {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.section(c, "光源亮度"));
        final TextView val = Ui.text(c, "—", Theme.HEADLINE, Theme.ON_SURFACE_VARIANT);
        val.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        card.addView(val);

        // 实测 LIGHT_OUTPUT 可设 0~100（0=亮度归零），不再误以为会被钳到 50
        SeekBar bar = Ui.slider(c, 100, 80);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                val.setText(p + "% · 未应用");
                val.setTextColor(Theme.WARNING);
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        card.addView(bar);

        LinearLayout scale = Ui.row(c);
        TextView s0 = Ui.text(c, "0%", Theme.LABEL, Theme.ON_SURFACE_FAINT);
        s0.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        scale.addView(s0);
        TextView s100 = Ui.text(c, "100%", Theme.LABEL, Theme.ON_SURFACE_FAINT);
        s100.setGravity(android.view.Gravity.END);
        s100.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        scale.addView(s100);
        card.addView(scale);

        LinearLayout row = Ui.row(c);
        Button apply = Ui.secondary(c, "应用亮度");
        apply.setOnClickListener(v -> {
            int lv = bar.getProgress();
            host.runPj("亮度 " + lv, "CONFIG_SET_LIGHT_OUTPUT", String.valueOf(lv));
            val.setText(lv + "% · 已应用");
            val.setTextColor(Theme.SUCCESS);
        });
        row.addView(apply);
        Button read = Ui.secondary(c, "读亮度");
        read.setOnClickListener(v -> {
            if (!host.hasPj()) { host.toast("先连接投影仪"); return; }
            host.runPjTask("读亮度", pc -> pc.call("CONFIG_GET_LIGHT_OUTPUT", "0") + "%",
                    (l, text, ok) -> {
                        val.setText(ok ? text : "读取失败");
                        val.setTextColor(ok ? Theme.ON_SURFACE : Theme.ERROR);
                    });
        });
        row.addView(read);
        card.addView(row);

        // 黑屏：亮度归零（激光无光输出，投影仪继续运行），再点恢复原亮度
        final int[] saved = {-1};
        final Button blackout = Ui.secondary(c, "黑屏");
        Ui.fullWidth(blackout);
        blackout.setOnClickListener(v -> {
            if (!host.hasPj()) { host.toast("先连接投影仪"); return; }
            if (saved[0] < 0) {
                host.runPjTask("黑屏", pc -> {
                    String cur = pc.call("CONFIG_GET_LIGHT_OUTPUT", "0");
                    pc.call("CONFIG_SET_LIGHT_OUTPUT", "0");
                    return cur;
                }, (l, text, ok) -> {
                    if (!ok) { host.toast("黑屏失败"); return; }
                    try { saved[0] = Integer.parseInt(text.trim()); }
                    catch (Exception e) { saved[0] = 80; }
                    blackout.setText("恢复画面");
                    blackout.setTextColor(Theme.WARNING);
                    val.setText("已黑屏（亮度归零）");
                    val.setTextColor(Theme.WARNING);
                });
            } else {
                int b = saved[0];
                saved[0] = -1;
                host.runPj("恢复画面", "CONFIG_SET_LIGHT_OUTPUT", String.valueOf(b));
                blackout.setText("黑屏");
                blackout.setTextColor(Theme.ON_SURFACE);
                val.setText(b + "% · 已恢复");
                val.setTextColor(Theme.SUCCESS);
            }
        });
        card.addView(blackout);
        return card;
    }

    // ---------------- 对焦 ----------------

    private View focusCard() {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.section(c, "对焦"));
        LinearLayout r1 = Ui.row(c);
        r1.addView(cmd("自动对焦", "NOTIFY_AUTO_FOCUS", null));
        r1.addView(cmd("焦点 +", "CONFIG_SET_FOCUS", "INC"));
        r1.addView(cmd("焦点 −", "CONFIG_SET_FOCUS", "DEC"));
        card.addView(r1);

        LinearLayout r2 = Ui.row(c);
        r2.addView(cmd("读焦点位置", "CONFIG_GET_FOCUS", "POS"));
        r2.addView(cmd("焦点 MAX", "CONFIG_SET_FOCUS", "MAX"));
        r2.addView(cmd("焦点 MIN", "CONFIG_SET_FOCUS", "MIN"));
        card.addView(r2);

        TextView tip = Ui.hint(c, "自动对焦在已合焦时看不出变化；MAX / MIN 是把焦点拉到两个尽头，若画面反而更糊，点另一个。");
        tip.setTextSize(Theme.LABEL);
        card.addView(tip);
        return card;
    }

    // ---------------- 画面 ----------------

    private View pictureCard() {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.section(c, "画面"));

        TextView vmuteTip = Ui.hint(c, "黑屏请用上方「光源亮度」卡片里的「黑屏」按钮（亮度归零实现）；pjctl 的画面静音接口不生效。");
        vmuteTip.setTextSize(Theme.LABEL);
        vmuteTip.setGravity(android.view.Gravity.START);
        card.addView(vmuteTip);

        LinearLayout r2 = Ui.row(c);
        r2.addView(cmd("对比 关", "CONFIG_SET_DYNAMIC_CONTRAST", "0"));
        r2.addView(cmd("对比 中", "CONFIG_SET_DYNAMIC_CONTRAST", "1"));
        r2.addView(cmd("对比 高", "CONFIG_SET_DYNAMIC_CONTRAST", "2"));
        card.addView(r2);

        LinearLayout r3 = Ui.row(c);
        r3.addView(cmd("预设 A（35）", "CONFIG_SET_PICTURE", "35"));
        r3.addView(cmd("预设 B（6）", "CONFIG_SET_PICTURE", "6"));
        r3.addView(cmd("读画面", "CONFIG_GET_PICTURE", null));
        card.addView(r3);

        TextView picTip = Ui.hint(c, "35 / 6 是投影仪的画面预设编号，具体效果以机身菜单为准。");
        picTip.setTextSize(Theme.LABEL);
        card.addView(picTip);

        card.addView(Ui.divider(c));
        TextView t = Ui.label(c, "投影方式");
        t.setPadding(0, 0, 0, Ui.dp(c, 6));
        card.addView(t);
        LinearLayout r4 = Ui.row(c);
        r4.addView(cmd("正投", "CONFIG_SET_PROJECTION", "0"));
        r4.addView(cmd("背投", "CONFIG_SET_PROJECTION", "1"));
        card.addView(r4);
        LinearLayout r5 = Ui.row(c);
        r5.addView(cmd("吊装正投", "CONFIG_SET_PROJECTION", "2"));
        r5.addView(cmd("吊装背投", "CONFIG_SET_PROJECTION", "3"));
        card.addView(r5);
        return card;
    }

    // ---------------- 校正 ----------------

    private View keystoneCard() {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.section(c, "画面校正"));
        LinearLayout r1 = Ui.row(c);
        r1.addView(cmd("放大", "CONFIG_SET_QC", "1 104"));
        r1.addView(cmd("缩小", "CONFIG_SET_QC", "1 -104"));
        card.addView(r1);
        LinearLayout r2 = Ui.row(c);
        r2.addView(cmd("上移", "CONFIG_SET_QC", "2 0 -13"));
        r2.addView(cmd("下移", "CONFIG_SET_QC", "2 0 13"));
        card.addView(r2);
        LinearLayout r3 = Ui.row(c);
        r3.addView(cmd("左移", "CONFIG_SET_QC", "2 -13 0"));
        r3.addView(cmd("右移", "CONFIG_SET_QC", "2 13 0"));
        card.addView(r3);

        Button reset = Ui.danger(c, "重置全部校正");
        reset.setOnClickListener(v -> confirmReset());
        Ui.fullWidth(reset);
        card.addView(reset);
        return card;
    }

    private void confirmReset() {
        new android.app.AlertDialog.Builder(host.activity())
                .setTitle("重置全部校正？")
                .setMessage("会清空梯形/缩放/位移校正，无法撤销。\n\n执行时投影仪会弹出它自己的「重置校正」界面；如果当时没人在机器旁边，这个界面可能卡住并吞掉遥控器按键。建议在投影仪旁操作。")
                .setNegativeButton("取消", null)
                .setPositiveButton("确认重置", (d, w) -> host.runPj("重置校正", "CONFIG_SET_QC", "5"))
                .show();
    }

    // ---------------- 氛围灯 ----------------

    private View ambientCard() {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.section(c, "氛围灯 / 刷新定时"));
        LinearLayout r1 = Ui.row(c);
        r1.addView(cmd("氛围灯 开", "CONFIG_SET_AMBIENT_LIGHT", "3 1 48"));
        r1.addView(cmd("氛围灯 关", "CONFIG_SET_AMBIENT_LIGHT", "3 0 48"));
        card.addView(r1);
        LinearLayout r2 = Ui.row(c);
        r2.addView(cmd("亮度低", "CONFIG_SET_AMBIENT_LIGHT", "9 40 48"));
        r2.addView(cmd("亮度高", "CONFIG_SET_AMBIENT_LIGHT", "9 200 48"));
        card.addView(r2);

        card.addView(Ui.divider(c));
        LinearLayout r3 = Ui.row(c);
        TextView lbl = Ui.label(c, "自动刷新间隔");
        lbl.setPadding(0, 0, Ui.dp(c, 8), 0);
        r3.addView(lbl);
        EditText hours = Ui.numberInput(c, "");
        hours.setText("4");
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, Ui.dp(c, Theme.INPUT_H), 1f);
        hlp.rightMargin = Ui.dp(c, 8);
        hours.setLayoutParams(hlp);
        r3.addView(hours);
        TextView unit = Ui.label(c, "小时");
        unit.setPadding(0, 0, Ui.dp(c, 8), 0);
        r3.addView(unit);
        Button set = Ui.secondary(c, "设置");
        set.setOnClickListener(v -> {
            String h = hours.getText().toString().trim();
            if (h.length() == 0) { host.toast("请输入小时数"); return; }
            host.runPj("刷新定时 " + h + "h", "CONFIG_SET_REFRESH", "0 " + h);
        });
        r3.addView(set);
        card.addView(r3);
        return card;
    }

    // ---------------- 工具 ----------------

    private Button cmd(String label, String cmd, String params) {
        Button b = Ui.secondary(c, label);
        b.setOnClickListener(v -> host.runPj(label, cmd, params, (l, text, ok) -> {
            if (!ok) return; // 失败已 toast
            boolean isRead = label.startsWith("读");
            String show = isRead
                    ? (text == null || text.length() == 0 ? "（空）" : text)
                    : "✓ 已发送";
            b.setText(show);
            b.postDelayed(() -> b.setText(label), isRead ? 2500 : 1200);
        }));
        return b;
    }
}
