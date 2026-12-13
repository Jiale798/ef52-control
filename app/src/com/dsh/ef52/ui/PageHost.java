package com.dsh.ef52.ui;

import android.app.Activity;
import android.content.Context;

import com.dsh.ef52.MouseController;
import com.dsh.ef52.PjctlClient;
import com.dsh.ef52.Remote;

/**
 * 页面访问宿主能力的唯一入口。
 * 页面不直接碰 MainActivity 的私有字段，避免 1000 行 Activity 里到处互相引用。
 */
public interface PageHost {

    Context ctx();

    Activity activity();

    void log(String s);

    void toast(String s);

    /** pjctl 客户端；未连接时为 null。 */
    PjctlClient pj();

    /** 共享的投影仪 ADB 连接。 */
    Remote adb();

    boolean hasPj();

    boolean hasAdb();

    /** 走 pjctl 发一条命令，结果写日志。 */
    void runPj(String label, String cmd, String params);

    /** 同上，带结果回调（成功回调在主线程）；sink 可为 null。 */
    void runPj(String label, String cmd, String params, ResultSink sink);

    /** 走投影仪 ADB 跑一段任务；sink 保证在主线程回调。 */
    void runAdb(String label, AdbTask task, ResultSink sink);

    /** 投影仪鼠标（指针叠加层 + ADB 点击）。 */
    MouseController mouse();

    /** 开关鼠标模式（内部处理异步连接与 UI 状态）。 */
    void toggleMouseMode(PageHost.ResultSink sink);

    /** 执行一段自定义 pjctl 逻辑（可多命令、可轮询），结果回主线程。 */
    void runPjTask(String label, PjTask task, ResultSink sink);

    /** 批量读 pjctl：cmds[i] = {cmd, params}，结果与 cmds 同序，失败为 null。 */
    void runPjBatch(String label, String[][] cmds, BatchSink sink);

    /** 一键投屏（内部会拉起接收端、请求录屏授权、启动前台服务）。 */
    void startCast();

    void stopCast();

    boolean casting();

    /** 投屏状态的展示文本。 */
    String castStatusText();

    /** 刷新顶栏的连接状态。 */
    void refreshTop();

    interface AdbTask {
        String run(Remote r) throws Exception;
    }

    interface PjTask {
        String run(PjctlClient c) throws Exception;
    }

    interface ResultSink {
        void onResult(String label, String text, boolean ok);
    }

    interface BatchSink {
        void onDone(String[] results);
    }
}
