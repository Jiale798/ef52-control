package com.dsh.ef52;

/**
 * 梯形校正辅助。
 *
 * 实测结论（HB76，固件 67013464LJWWV123）：
 *  · CONFIG_GET_QC 能读到四个角坐标，但 CONFIG_SET_QC 只接受
 *    「1 步进 / 2 位移 / 5 重置」这几种指令，写完整四角坐标不生效；
 *  · NOTIFY_AUTO_CORRECTION 返回 SUCCESS 但不会改变 QC，也不动镜头 —— 是空实现；
 *  · 自动梯形校正在这台机器上只能在机身菜单触发（遥控器），HTTP 接口没开放。
 *
 * 所以这里的 trigger() 不再假装"一键校正"，而是：发指令 → 轮询校正值 →
 * 明确告诉用户到底发生了什么，避免出现"点了没反应"的黑色体验。
 */
public class AutoKeystone {

    /** 未做任何校正时的四角：0,0 1919,0 1919,1079 0,1079 */
    private static final String FLAT = "0 0 1919 0 1919 1079 0 1079";

    public static String read(PjctlClient c) {
        String qc = safe(c, "CONFIG_GET_QC", null);
        return "校正值 " + qc + "\n" + verdict(qc)
                + "\n自动校正开关=" + safe(c, "CONFIG_GET_AUTO_CORRECTION", null)
                + "  开机校正=" + safe(c, "CONFIG_GET_STARTUP_CORRECTION", null);
    }

    /** 触发一次，并轮询对比结果。 */
    public static String trigger(PjctlClient c) throws Exception {
        String before = c.call("CONFIG_GET_QC", null);
        c.call("NOTIFY_AUTO_CORRECTION", null);

        String after = before;
        for (int i = 0; i < 4; i++) {
            Thread.sleep(700);
            after = c.call("CONFIG_GET_QC", null);
            if (!same(before, after)) break;
        }

        if (same(before, after)) {
            return "已发送自动校正指令，但校正值没有变化。\n"
                    + "这台固件的 HTTP 接口只回 SUCCESS、不执行梯形运算（已实测多次）。\n"
                    + "请用投影仪遥控器按 [自动校正]，或机身菜单 → 设置 → 梯形校正。\n"
                    + "当前校正值：" + before + "\n" + verdict(before);
        }
        return "校正值已变化：" + before + " → " + after + "\n" + verdict(after);
    }

    /** 判断当前是否处于"未校正"状态。 */
    public static String verdict(String qc) {
        if (qc == null) return "读不到校正值";
        if (qc.trim().equals(FLAT)) {
            return "状态：未做梯形校正（四角仍是完整画面）";
        }
        return "状态：已有梯形/缩放校正";
    }

    private static boolean same(String a, String b) {
        return a != null && a.trim().equals(b == null ? null : b.trim());
    }

    private static String safe(PjctlClient c, String cmd, String params) {
        try {
            String r = c.call(cmd, params);
            return r == null || r.length() == 0 ? "-" : r;
        } catch (Exception e) {
            return "FAIL";
        }
    }
}
