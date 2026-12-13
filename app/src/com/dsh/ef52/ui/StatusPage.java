package com.dsh.ef52.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 状态页：17 项设备数据一次性读取，失败项单独标出来。 */
public class StatusPage implements Page {

    private static final String[][] ITEMS = {
            {"型号", "CONFIG_GET_PRODUCT_NAME", null},
            {"序列号", "CONFIG_GET_PJ_SNO", "1"},
            {"光源时长", "CONFIG_GET_LIGHT_TIME", null},
            {"亮度", "CONFIG_GET_LIGHT_OUTPUT", "0"},
            {"待机模式", "CONFIG_GET_PJ_STANDBY_MODE", null},
            {"投射距离", "CONFIG_GET_MEASURE_DISTANCE", null},
            {"固件版本", "CONFIG_GET_PJ_VER", "0"},
            {"校正值", "CONFIG_GET_QC", null},
            {"自动对焦", "CONFIG_GET_AUTO_FOCUS", "0"},
            {"焦点位置", "CONFIG_GET_FOCUS", "POS"},
            {"色温", "CONFIG_GET_COLOR_TEMP", null},
            {"RGB 增益", "CONFIG_GET_COLOR_GAIN", "0"},
            {"投影方式", "CONFIG_GET_PROJECTION", null},
            {"画面偏好", "CONFIG_GET_PICTURE", null},
            {"动态对比", "CONFIG_GET_DYNAMIC_CONTRAST", null},
            {"画面静音（接口无效）", "CONFIG_GET_VMUTE", null},
            {"自动校正", "CONFIG_GET_AUTO_CORRECTION", null},
    };

    private final PageHost host;
    private Context c;
    private final List<TextView> valueViews = new ArrayList<>();
    private TextView summary;
    private Button refreshBtn;

    public StatusPage(PageHost h) { this.host = h; }

    public String key() { return "status"; }

    public String title() { return "状态"; }

    public void onShow() { }

    public void onHide() { }

    public View build() {
        c = host.ctx();
        LinearLayout root = Ui.column(c);
        root.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), Ui.dp(c, 28));

        LinearLayout head = Ui.card(c);
        head.addView(Ui.section(c, "设备状态"));
        summary = Ui.mono(c, "点「刷新全部」读取 " + ITEMS.length + " 项当前配置。", Theme.BODY_SMALL);
        head.addView(summary);
        refreshBtn = Ui.primary(c, "刷新全部");
        refreshBtn.setOnClickListener(v -> refreshAll());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, Theme.BTN_H));
        blp.topMargin = Ui.dp(c, 10);
        refreshBtn.setLayoutParams(blp);
        head.addView(refreshBtn);
        root.addView(head);

        LinearLayout list = Ui.card(c);
        list.addView(Ui.section(c, "配置明细"));
        for (int i = 0; i < ITEMS.length; i++) {
            LinearLayout row = Ui.row(c);
            row.setPadding(0, Ui.dp(c, 5), 0, Ui.dp(c, 5));

            TextView name = Ui.text(c, ITEMS[i][0], Theme.BODY_SMALL, Theme.ON_SURFACE_VARIANT);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(name);

            TextView val = Ui.text(c, "—", Theme.LABEL, Theme.ON_SURFACE);
            val.setTypeface(android.graphics.Typeface.MONOSPACE);
            val.setGravity(Gravity.END);
            val.setMaxLines(2);
            val.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f));
            row.addView(val);
            valueViews.add(val);
            list.addView(row);
        }
        root.addView(list);

        return root;
    }

    private void refreshAll() {
        if (!host.hasPj()) {
            host.toast("先连接投影仪");
            return;
        }
        if (refreshBtn != null) {
            refreshBtn.setEnabled(false);
            refreshBtn.setText("读取中…");
        }
        String[][] cmds = new String[ITEMS.length][];
        for (int i = 0; i < ITEMS.length; i++) {
            cmds[i] = new String[]{ITEMS[i][1], ITEMS[i][2]};
        }
        host.runPjBatch("刷新全部状态", cmds, results -> {
            if (refreshBtn != null) {
                refreshBtn.setEnabled(true);
                refreshBtn.setText("刷新全部");
            }
            int ok = 0;
            for (int i = 0; i < results.length && i < valueViews.size(); i++) {
                TextView v = valueViews.get(i);
                if (results[i] == null) {
                    v.setText("读取失败");
                    v.setTextColor(Theme.ERROR);
                } else if ("CONFIG_GET_QC".equals(ITEMS[i][1])) {
                    v.setText(com.dsh.ef52.AutoKeystone.verdict(results[i]));
                    v.setTextColor(Theme.ON_SURFACE);
                    ok++;
                } else if ("CONFIG_GET_LIGHT_TIME".equals(ITEMS[i][1])) {
                    v.setText(results[i] + "（原始值，单位待确认）");
                    v.setTextColor(Theme.ON_SURFACE);
                    ok++;
                } else if ("CONFIG_GET_MEASURE_DISTANCE".equals(ITEMS[i][1])) {
                    v.setText(distanceText(results[i]));
                    v.setTextColor(Theme.ON_SURFACE);
                    ok++;
                } else {
                    v.setText(results[i].length() == 0 ? "（空）" : results[i]);
                    v.setTextColor(Theme.ON_SURFACE);
                    ok++;
                }
            }
            if (summary != null) {
                summary.setText("已读取 " + ok + "/" + valueViews.size() + " 项  ·  "
                        + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                        .format(new java.util.Date()));
            }
        });
    }

    /** 投射距离：mm → 米，失败保留原值并带单位。 */
    private static String distanceText(String s) {
        try {
            float mm = Float.parseFloat(s.trim());
            return String.format(java.util.Locale.US, "%.2f 米", mm / 1000f);
        } catch (Exception e) {
            return s + " mm";
        }
    }
}
