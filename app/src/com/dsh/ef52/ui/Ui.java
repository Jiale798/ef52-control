package com.dsh.ef52.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * 手写 Material 3 风格组件工厂。
 * 所有组件都返回原生 View，不引入任何依赖；按压反馈用 RippleDrawable（API 21+）。
 */
public final class Ui {

    private Ui() { }

    // ---------------- 单位 ----------------

    public static int dp(Context c, int v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static float sp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().scaledDensity;
    }

    // ---------------- 背景 ----------------

    public static GradientDrawable round(int color, int radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundStroke(int fill, int strokeColor, int radiusDp, Context c) {
        GradientDrawable d = round(fill, radiusDp, c);
        d.setStroke(Math.max(1, dp(c, 1)), strokeColor);
        return d;
    }

    /** 圆角 ripple：mask 用同样的圆角，点击水波不会溢出。 */
    public static RippleDrawable ripple(int contentColor, int radiusDp, Context c) {
        GradientDrawable content = round(contentColor, radiusDp, c);
        GradientDrawable mask = round(0xFFFFFFFF, radiusDp, c);
        return new RippleDrawable(ColorStateList.valueOf(Theme.STATE_LAYER), content, mask);
    }

    public static RippleDrawable rippleStroke(int fill, int strokeColor, int radiusDp, Context c) {
        GradientDrawable content = roundStroke(fill, strokeColor, radiusDp, c);
        GradientDrawable mask = round(0xFFFFFFFF, radiusDp, c);
        return new RippleDrawable(ColorStateList.valueOf(Theme.STATE_LAYER), content, mask);
    }

    // ---------------- 排版 ----------------

    public static TextView text(Context c, String s, float sizeSp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    public static TextView section(Context c, String title) {
        TextView t = text(c, title, Theme.SECTION, Theme.PRIMARY);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLetterSpacing(0.06f);
        t.setPadding(0, dp(c, 18), 0, dp(c, 8));
        return t;
    }

    public static TextView label(Context c, String s) {
        TextView t = text(c, s, Theme.BODY_SMALL, Theme.ON_SURFACE_VARIANT);
        return t;
    }

    public static TextView value(Context c, String s) {
        TextView t = text(c, s, Theme.BODY, Theme.ON_SURFACE);
        t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    public static TextView mono(Context c, String s, float sizeSp) {
        TextView t = text(c, s, sizeSp, Theme.ON_SURFACE_VARIANT);
        t.setTypeface(Typeface.MONOSPACE);
        t.setLineSpacing(dp(c, 2), 1f);
        return t;
    }

    // ---------------- 容器 ----------------

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = column(c);
        l.setBackground(roundStroke(Theme.SURFACE_CONTAINER, Theme.OUTLINE_VARIANT, Theme.R_CARD, c));
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 12);
        l.setLayoutParams(lp);
        return l;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Theme.OUTLINE_VARIANT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1)));
        lp.topMargin = dp(c, 10);
        lp.bottomMargin = dp(c, 10);
        v.setLayoutParams(lp);
        return v;
    }

    // ---------------- 按钮 ----------------

    private static Button base(Context c, String label) {
        Button b = new Button(c);
        b.setText(label);
        b.setTextSize(Theme.BODY);
        b.setAllCaps(false);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);
        b.setHapticFeedbackEnabled(true);
        b.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
            }
            return false;
        });
        return b;
    }

    /** 主操作：填充主色。 */
    public static Button primary(Context c, String label) {
        Button b = base(c, label);
        b.setTextColor(Theme.ON_PRIMARY);
        b.setBackground(ripple(Theme.PRIMARY, Theme.R_BUTTON, c));
        b.setLayoutParams(btnLp(c, ViewGroup.LayoutParams.MATCH_PARENT, 52));
        return b;
    }

    /** 次操作：容器底色 + 描边。 */
    public static Button secondary(Context c, String label) {
        Button b = base(c, label);
        b.setTextColor(Theme.ON_SURFACE);
        b.setBackground(rippleStroke(Theme.SURFACE_HIGHEST, Theme.OUTLINE_VARIANT, Theme.R_INPUT, c));
        b.setLayoutParams(btnLp(c, 0, Theme.BTN_H, 1f));
        return b;
    }

    /** 纯文字操作。 */
    public static Button textButton(Context c, String label) {
        Button b = base(c, label);
        b.setTextColor(Theme.PRIMARY);
        b.setBackground(ripple(0x00000000, Theme.R_SMALL, c));
        b.setLayoutParams(btnLp(c, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.BTN_H));
        return b;
    }

    /** 危险操作。 */
    public static Button danger(Context c, String label) {
        Button b = base(c, label);
        b.setTextColor(Theme.ERROR);
        b.setBackground(rippleStroke(Theme.ERROR_CONTAINER, Theme.ERROR, Theme.R_INPUT, c));
        b.setLayoutParams(btnLp(c, 0, Theme.BTN_H, 1f));
        return b;
    }

    /** 分段 / 筛选 chip。 */
    public static Button chip(Context c, String label) {
        Button b = base(c, label);
        b.setTextSize(Theme.BODY_SMALL);
        b.setTextColor(Theme.ON_SURFACE_VARIANT);
        b.setBackground(rippleStroke(Theme.SURFACE_HIGHEST, Theme.OUTLINE_VARIANT, Theme.R_CHIP, c));
        b.setLayoutParams(btnLp(c, 0, Theme.CHIP_H, 1f));
        return b;
    }

    /** 垂直容器里让按钮占满一行（secondary/danger/chip 默认是水平等分用的）。 */
    public static void fullWidth(Button b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, b.getLayoutParams().height);
        lp.setMargins(dp(b.getContext(), 3), dp(b.getContext(), 3),
                dp(b.getContext(), 3), dp(b.getContext(), 3));
        b.setLayoutParams(lp);
    }

    public static void chipSelected(Button b, boolean on) {
        Context c = b.getContext();
        b.setTextColor(on ? Theme.ON_PRIMARY_CONTAINER : Theme.ON_SURFACE_VARIANT);
        b.setBackground(on
                ? rippleStroke(Theme.PRIMARY_CONTAINER, Theme.PRIMARY, Theme.R_CHIP, c)
                : rippleStroke(Theme.SURFACE_HIGHEST, Theme.OUTLINE_VARIANT, Theme.R_CHIP, c));
    }

    private static LinearLayout.LayoutParams btnLp(Context c, int width, int heightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, dp(c, heightDp));
        lp.setMargins(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3));
        return lp;
    }

    private static LinearLayout.LayoutParams btnLp(Context c, int width, int heightDp, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, dp(c, heightDp), weight);
        lp.setMargins(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3));
        return lp;
    }

    // ---------------- 输入 ----------------

    public static EditText input(Context c, String hint, int inputType) {
        EditText e = new EditText(c);
        e.setTextSize(Theme.BODY);
        e.setTextColor(Theme.ON_SURFACE);
        e.setHintTextColor(Theme.ON_SURFACE_FAINT);
        e.setHint(hint);
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        e.setBackground(roundStroke(Theme.SURFACE_LOWEST, Theme.OUTLINE, Theme.R_INPUT, c));
        e.setLayoutParams(new LinearLayout.LayoutParams(0, dp(c, Theme.INPUT_H), 1f));
        return e;
    }

    public static EditText numberInput(Context c, String hint) {
        return input(c, hint, InputType.TYPE_CLASS_NUMBER);
    }

    // ---------------- 滑块 ----------------

    public static SeekBar slider(Context c, int max, int progress) {
        SeekBar s = new SeekBar(c);
        s.setMax(max);
        s.setProgress(progress);
        s.setProgressTintList(ColorStateList.valueOf(Theme.PRIMARY));
        s.setThumbTintList(ColorStateList.valueOf(Theme.PRIMARY));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(Theme.OUTLINE));
        s.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 40)));
        return s;
    }

    // ---------------- 开关行 ----------------

    public static LinearLayout switchRow(Context c, String title, String sub,
                                         boolean checked, CompoundButton.OnCheckedChangeListener l) {
        LinearLayout row = row(c);
        row.setPadding(0, dp(c, 8), 0, dp(c, 8));
        LinearLayout texts = column(c);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t = text(c, title, Theme.BODY, Theme.ON_SURFACE);
        texts.addView(t);
        if (sub != null && sub.length() > 0) {
            TextView s = text(c, sub, Theme.LABEL, Theme.ON_SURFACE_FAINT);
            s.setPadding(0, dp(c, 2), 0, 0);
            texts.addView(s);
        }
        row.addView(texts);
        Switch sw = new Switch(c);
        sw.setChecked(checked);
        if (l != null) sw.setOnCheckedChangeListener(l);
        sw.setPadding(0, 0, 0, 0);
        row.addView(sw);
        return row;
    }

    // ---------------- 状态 ----------------

    /** 带圆点的状态胶囊，例如「● 已连接 HB76」。 */
    public static LinearLayout statusChip(Context c, String text, int color) {
        LinearLayout l = row(c);
        l.setBackground(round(Theme.SURFACE_CONTAINER_HIGH, Theme.R_PILL, c));
        l.setPadding(dp(c, 10), dp(c, 5), dp(c, 12), dp(c, 5));
        View dot = new View(c);
        GradientDrawable d = round(color, Theme.R_PILL, c);
        d.setShape(GradientDrawable.OVAL);
        dot.setBackground(d);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(c, 7), dp(c, 7));
        dlp.rightMargin = dp(c, 6);
        l.addView(dot, dlp);
        TextView t = text(c, text, Theme.LABEL, Theme.ON_SURFACE);
        l.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.setLayoutParams(lp);
        return l;
    }

    /** 一行「标签 —— 值」。 */
    public static LinearLayout statusRow(Context c, String label, String value) {
        LinearLayout r = row(c);
        r.setPadding(0, dp(c, 4), 0, dp(c, 4));
        TextView l = text(c, label, Theme.BODY_SMALL, Theme.ON_SURFACE_VARIANT);
        l.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(l);
        TextView v = text(c, value, Theme.BODY_SMALL, Theme.ON_SURFACE);
        v.setTypeface(Typeface.MONOSPACE);
        v.setGravity(Gravity.END);
        r.addView(v);
        return r;
    }

    /** 空状态 / 加载态占位。 */
    public static TextView hint(Context c, String text) {
        TextView t = text(c, text, Theme.BODY_SMALL, Theme.ON_SURFACE_FAINT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(c, 20), 0, dp(c, 20));
        return t;
    }

    public static void margin(View v, int left, int top, int right, int bottom, Context c) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp instanceof LinearLayout.LayoutParams) {
            ((LinearLayout.LayoutParams) lp).setMargins(
                    dp(c, left), dp(c, top), dp(c, right), dp(c, bottom));
            v.setLayoutParams(lp);
        }
    }

    public static Drawable transparent() {
        return new GradientDrawable();
    }
}
