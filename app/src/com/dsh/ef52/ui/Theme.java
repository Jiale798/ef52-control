package com.dsh.ef52.ui;

/**
 * 设计 token（Material 3 role 命名，纯手写实现）。
 * 色值对比度经实测：正文 15.7:1、次要文字 10.0:1、三级 6.2:1、primary 10.7:1。
 * 所有尺寸单位 dp / sp，由 {@link Ui} 换算；字号一律 sp，跟随系统字体缩放。
 */
public final class Theme {

    private Theme() { }

    // ---------------- 表面（tonal elevation 阶梯，深色下不用阴影） ----------------
    public static final int SURFACE_LOWEST = 0xFF080B0F;
    public static final int SURFACE = 0xFF0E1116;
    public static final int SURFACE_LOW = 0xFF12161C;
    public static final int SURFACE_CONTAINER = 0xFF171C24;
    public static final int SURFACE_CONTAINER_HIGH = 0xFF1E242E;
    public static final int SURFACE_HIGHEST = 0xFF262E3A;

    // ---------------- 描边 ----------------
    /** 卡片内分隔、细描边（非文本，低对比是刻意的） */
    public static final int OUTLINE_VARIANT = 0xFF2C333E;
    /** 输入框、需要明确边界的描边（6.2:1） */
    public static final int OUTLINE = 0xFF6B7787;

    // ---------------- 文字 ----------------
    public static final int ON_SURFACE = 0xFFE6EAF2;
    public static final int ON_SURFACE_VARIANT = 0xFFB3BDCC;
    public static final int ON_SURFACE_FAINT = 0xFF8A94A6;

    // ---------------- 主色 ----------------
    public static final int PRIMARY = 0xFF7FD9F5;
    public static final int ON_PRIMARY = 0xFF06202B;
    public static final int PRIMARY_CONTAINER = 0xFF0A2E3B;
    public static final int ON_PRIMARY_CONTAINER = 0xFF8FE0F8;

    // ---------------- 语义色 ----------------
    public static final int SUCCESS = 0xFF8FE0A8;
    public static final int SUCCESS_CONTAINER = 0xFF12301D;
    public static final int WARNING = 0xFFFFC46B;
    public static final int ERROR = 0xFFFFB4AB;
    public static final int ERROR_CONTAINER = 0xFF3A1210;
    public static final int ON_ERROR_CONTAINER = 0xFFFFDAD6;

    // ---------------- 字号（sp） ----------------
    public static final float DISPLAY = 32f;
    public static final float HEADLINE = 22f;
    public static final float TITLE = 20f;
    public static final float TITLE_MEDIUM = 16f;
    public static final float BODY = 14f;
    public static final float BODY_LARGE = 16f;
    public static final float BODY_SMALL = 12f;
    public static final float LABEL = 12f;
    public static final float SECTION = 13f;
    public static final float MONO = 12f;

    // ---------------- 间距（4dp 网格） ----------------
    public static final int S1 = 4;
    public static final int S2 = 8;
    public static final int S3 = 12;
    public static final int S4 = 16;
    public static final int S6 = 24;
    public static final int S8 = 32;

    // ---------------- 圆角（4 / 8 / 12 / 16 / 24 / full） ----------------
    public static final int R_SMALL = 8;
    public static final int R_INPUT = 12;
    public static final int R_CARD = 16;
    public static final int R_BUTTON = 24;
    public static final int R_CHIP = 24;
    public static final int R_PILL = 999;

    // ---------------- 尺寸（dp） ----------------
    public static final int TOUCH_MIN = 48;
    public static final int BTN_H = 48;
    public static final int CHIP_H = 40;
    public static final int INPUT_H = 48;
    public static final int DPAD_KEY = 60;
    public static final int DPAD_CENTER = 68;

    /** 按下状态层：primary 16%，比白色叠加更贴主题。 */
    public static final int STATE_LAYER = 0x297FD9F5;

    // ---------------- 动效（ms） ----------------
    public static final int MOTION_SHORT = 150;
    public static final int MOTION_MEDIUM = 250;
}
