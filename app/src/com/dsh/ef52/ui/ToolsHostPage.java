package com.dsh.ef52.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * 工具页：顶部二级分段「调机 / 系统」。
 * 调机 = EnhancePage（梯形校正/帧率/分辨率/旋转/内存），系统 = ToolsPage（精简/自定义命令/Shizuku）。
 * 5 个平级 tab 合并成 4 个：控制 / 状态 / 投屏 / 工具，把低频调机功能收到第二层。
 */
public class ToolsHostPage implements Page {

    private final PageHost host;
    private final EnhancePage enhance;
    private final ToolsPage tools;
    private Context c;
    private ScrollView scroll;
    private LinearLayout container;
    private View enhanceView, toolsView;
    private Button segTune, segSys;
    private int current = 0;

    public ToolsHostPage(PageHost h) {
        this.host = h;
        this.enhance = new EnhancePage(h);
        this.tools = new ToolsPage(h);
    }

    public String key() { return "tools"; }

    public String title() { return "工具"; }

    public void onShow() {
        if (current == 0) enhance.onShow(); else tools.onShow();
    }

    public void onHide() {
        enhance.onHide();
        tools.onHide();
    }

    public View build() {
        c = host.ctx();
        LinearLayout root = Ui.column(c);

        // 顶部二级分段
        LinearLayout seg = Ui.row(c);
        seg.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), Ui.dp(c, 6));
        segTune = Ui.chip(c, "调机");
        segTune.setOnClickListener(v -> show(0));
        seg.addView(segTune);
        segSys = Ui.chip(c, "系统");
        segSys.setOnClickListener(v -> show(1));
        seg.addView(segSys);
        root.addView(seg);

        // 子页容器（可滚动，子页自带左右 padding）
        scroll = new ScrollView(c);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        container = Ui.column(c);
        scroll.addView(container);

        enhanceView = enhance.build();
        toolsView = tools.build();
        show(0);
        return root;
    }

    private void show(int which) {
        if (container == null) return;
        current = which;
        container.removeAllViews();
        container.addView(which == 0 ? enhanceView : toolsView);
        Ui.chipSelected(segTune, which == 0);
        Ui.chipSelected(segSys, which == 1);
        if (which == 0) enhance.onShow(); else tools.onShow();
    }
}
