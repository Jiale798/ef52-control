package com.dsh.ef52.state;

/**
 * 投屏运行态（线程安全 holder）。
 *
 * 替代原来 CastService 上散落的 4 个 {@code public static volatile}：
 * running / state / frames / sentBytes。服务在工作线程里写，UI 主线程读；
 * 字段全部 volatile，单值读写原子，跨线程可见。
 *
 * 前提：CastService 与 UI 同进程（AndroidManifest 未设 android:process），
 * 共享本单例成立；若将来把服务拆进程，需改成 binder / 广播 / 文件。
 */
public final class CastState {

    private static final CastState INSTANCE = new CastState();

    /** 是否正在投屏。 */
    public volatile boolean running;

    /** 人类可读的当前阶段，如「抓屏中，等待投影仪」「投屏中 → 192.168.0.136:9999」。 */
    public volatile String state = "未开始";

    /** 已发出的 H.264 帧数。 */
    public volatile int frames;

    /** 已发出的字节数。 */
    public volatile long sentBytes;

    /** 推流尺寸与目标，由 MainActivity 在启动投屏时写入。 */
    public volatile int w;
    public volatile int h;
    public volatile int dpi;
    public volatile String host = "";

    public static CastState get() { return INSTANCE; }

    private CastState() { }
}
