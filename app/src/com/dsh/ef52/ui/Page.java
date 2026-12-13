package com.dsh.ef52.ui;

import android.view.View;

/** 一个 tab 页。build() 只在页面首次显示时调用一次，之后复用同一个 View。 */
public interface Page {

    String key();

    String title();

    View build();

    /** 页面切到前台（可用来刷新状态）。 */
    void onShow();

    /** 页面切到后台（可用来停定时器）。 */
    void onHide();
}
