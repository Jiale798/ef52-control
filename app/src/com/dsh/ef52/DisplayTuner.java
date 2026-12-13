package com.dsh.ef52;

/**
 * 投影仪显示与内存：帧率、分辨率、一键清理内存。
 * 全部走投影仪 ADB（shell uid 2000），不需要 root。
 *
 * HB76 实测：
 *  · 面板只有两个显示模式 —— mode 1 = 3840x2160@50Hz，mode 2 = 3840x2160@60Hz；
 *    写 settings peak/min_refresh_rate 会让 SurfaceFlinger 真正切 mActiveModeId。
 *  · wm size 改的是逻辑分辨率（物理仍 3840x2160），可切 4K/2K/1080p/720p。
 */
public class DisplayTuner {

    /** 该机型实际只有 50 / 60 两档。 */
    public static final int[] FPS_LIST = {50, 60};

    /** {宽, 高, density}，density 按 4K=640 等比。 */
    public static final int[][] RES_LIST = {
            {3840, 2160, 640},
            {2560, 1440, 426},
            {1920, 1080, 320},
            {1280, 720, 213},
    };

    public static final String[] RES_LABEL = {"4K 2160p", "2K 1440p", "1080p", "720p"};

    // ---------------- 读 ----------------

    public static String read(Remote r) throws Exception {
        String size = flat(r.exec("wm size"));
        String density = flat(r.exec("wm density"));
        String mode = modeId(r);
        String modes = r.exec("dumpsys display | grep -m1 -o 'supportedModes \\[[^]]*\\]'").trim();
        return size + "\n" + density + "\n" + mode + "\n" + (modes.length() == 0 ? "-" : modes);
    }

    public static String memInfo(Remote r) throws Exception {
        String m = r.exec("dumpsys meminfo | grep -E 'Total RAM|Free RAM|Used RAM'").trim();
        return m.length() == 0 ? "读不到 meminfo" : m.replace('\n', ' ');
    }

    // ---------------- 帧率 ----------------

    public static String setFps(Remote r, int fps) throws Exception {
        String before = modeId(r);
        r.exec("settings put system peak_refresh_rate " + fps
                + "; settings put system min_refresh_rate " + fps);
        Thread.sleep(900);
        String after = modeId(r);
        return "目标 " + fps + " Hz：" + before + " → " + after
                + (before.equals(after) ? "（没切换，当前已是该模式）" : "");
    }

    /** 解除帧率锁定，交回系统按内容自适应。 */
    public static String resetFps(Remote r) throws Exception {
        r.exec("settings delete system peak_refresh_rate; settings delete system min_refresh_rate");
        Thread.sleep(400);
        return "已恢复自适应，" + modeId(r);
    }

    // ---------------- 分辨率 ----------------

    public static String setRes(Remote r, int w, int h, int dpi) throws Exception {
        r.exec("wm size " + w + "x" + h + "; wm density " + dpi);
        Thread.sleep(600);
        return "已切换 " + w + "x" + h + " / " + dpi + "dpi  →  " + flat(r.exec("wm size"));
    }

    /** 回到这台投影仪的出厂状态：逻辑 1920x1080 / 320dpi。 */
    public static String resetRes(Remote r) throws Exception {
        r.exec("wm size 1920x1080; wm density 320");
        Thread.sleep(600);
        return "已恢复出厂 1920x1080 → " + flat(r.exec("wm size")) + "  " + flat(r.exec("wm density"));
    }

    // ---------------- 画面旋转 ----------------

    /** 画面旋转：0=正常 1=90° 2=180° 3=270°。走 settings user_rotation，关自动旋转。 */
    public static String setRotation(Remote r, int rot) throws Exception {
        r.exec("settings put system user_rotation " + rot
                + "; settings put system accelerometer_rotation 0");
        Thread.sleep(500);
        String o = r.exec("dumpsys display | grep -m1 -o 'orientation=[0-9]*'").trim();
        String name = rot == 0 ? "0°（正常）" : rot == 1 ? "90°" : rot == 2 ? "180°" : "270°";
        return "画面旋转 " + name + " → " + (o.length() == 0 ? "?" : o.replace("orientation=", "") + "°");
    }

    // ---------------- 内存 ----------------

    /**
     * 一键清理内存：同步脏页 → 结束所有后台进程 → 回收缓存 → 再同步。
     * 先 sync 再 kill-all，避免被杀的进程丢掉未落盘数据。
     */
    public static String cleanMem(Remote r) throws Exception {
        String before = memInfo(r);
        r.exec("sync; am kill-all; pm trim-caches 100G; am kill-all; sync");
        Thread.sleep(1200);
        String after = memInfo(r);
        String free = r.exec("cat /proc/meminfo | grep -m1 MemAvailable").trim();
        return "清理前: " + before + "\n清理后: " + after + "\n" + free;
    }

    /** 强制停掉指定包并确认是否还在跑。 */
    public static String killPackage(Remote r, String pkg) throws Exception {
        String pid = r.exec("am force-stop " + pkg + "; sleep 0.4; pidof " + pkg).trim();
        return pkg + (pid.length() == 0 ? " 已停止" : " 仍在运行 pid=" + pid);
    }

    private static String modeId(Remote r) throws Exception {
        String m = r.exec("dumpsys display | grep -m1 -o 'mActiveModeId=[0-9]*'").trim();
        return m.length() == 0 ? "modeId=?" : m;
    }

    private static String flat(String s) {
        return s.replace('\n', ' ').replace("  ", " ").trim();
    }
}
