package com.dsh.ef52;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.media.projection.MediaProjectionManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.dsh.ef52.ui.CastPage;
import com.dsh.ef52.ui.ControlPage;
import com.dsh.ef52.ui.Page;
import com.dsh.ef52.ui.PageHost;
import com.dsh.ef52.ui.StatusPage;
import com.dsh.ef52.ui.Theme;
import com.dsh.ef52.ui.ToolsHostPage;
import com.dsh.ef52.ui.Ui;
import com.dsh.ef52.state.CastState;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 应用外壳：顶栏 + tab + 页面容器 + 日志。
 * 具体页面在 com.dsh.ef52.ui 下，各自 build() 自己的 View；
 * 连接、ADB、投屏这些跨页能力通过 {@link PageHost} 暴露给页面。
 */
public class MainActivity extends Activity implements PageHost {

    private static final int REQ_CAST = 4001;
    private static final int ADB_PORT = 5555;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final ExecutorService scanPool = Executors.newFixedThreadPool(32);
    private volatile boolean scanning;
    private final java.util.concurrent.atomic.AtomicInteger sweepPending =
            new java.util.concurrent.atomic.AtomicInteger();
    private final MouseController mouse = new MouseController();
    private final Remote remote = new Remote();

    private PjctlClient client;
    private String ipHost = PjctlClient.DEFAULT_HOST;
    private String deviceName = "";
    private String deviceSn = "";

    private TextView statusChip;
    private LinearLayout tabBar;
    private FrameLayout content;
    private ScrollView scroll;
    private TextView logView;
    private View logPanel;
    private boolean logExpanded;

    private String tab = "control";
    private Page currentPage;
    private final Map<String, Page> pages = new LinkedHashMap<>();
    private final Map<String, View> pageViews = new LinkedHashMap<>();
    private long lastMouseToggle;

    private int castW = 1280, castH = 720, castDpi = 240;
    private String castHost = PjctlClient.DEFAULT_HOST;

    private final StringBuilder logBuf = new StringBuilder();

    /** mDNS 发现的设备：ip -> 服务名，去重。 */
    private final Set<String> foundHosts = new LinkedHashSet<>();
    private final Map<String, String> foundNames = new LinkedHashMap<>();
    private LinearLayout foundList;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setBackgroundDrawableResource(android.R.color.black);
        setContentView(buildShell());

        pages.put("control", new ControlPage(this));
        pages.put("status", new StatusPage(this));
        pages.put("cast", new CastPage(this));
        pages.put("tools", new ToolsHostPage(this));

        switchTab("control");
        log("EF-52 控制台 v1.3 就绪，默认 " + PjctlClient.DEFAULT_HOST + ":8080");

        try {
            rikka.shizuku.Shizuku.addRequestPermissionResultListener((code, result) ->
                    log("Shizuku 授权: " + (result == android.content.pm.PackageManager.PERMISSION_GRANTED
                            ? "已允许" : "被拒绝")));
        } catch (Throwable t) {
            log("Shizuku 组件不可用: " + t.getClass().getSimpleName());
        }
    }

    // ---------------- 外壳 ----------------

    private View buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.SURFACE);

        // 顶栏
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 6));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView title = Ui.text(this, "EF-52 控制台", Theme.TITLE, Theme.ON_SURFACE);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titles.addView(title);
        TextView sub = Ui.text(this, "EPSON EF-52（机型 HB76）· 4K 激光投影", Theme.LABEL, Theme.ON_SURFACE_FAINT);
        sub.setPadding(0, Ui.dp(this, 2), 0, 0);
        titles.addView(sub);
        header.addView(titles);

        statusChip = Ui.text(this, "未连接 · 点此连接", Theme.LABEL, Theme.ON_SURFACE_FAINT);
        statusChip.setBackground(Ui.roundStroke(Theme.SURFACE_CONTAINER_HIGH, Theme.OUTLINE, Theme.R_PILL, this));
        statusChip.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        statusChip.setOnClickListener(v -> showConnectDialog());
        header.addView(statusChip);
        root.addView(header);

        // tab
        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        String[][] tabs = {{"control", "控制"}, {"status", "状态"},
                {"cast", "投屏"}, {"tools", "工具"}};
        for (int i = 0; i < tabs.length; i++) {
            final String key = tabs[i][0];
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView label = Ui.text(this, tabs[i][1], Theme.BODY_SMALL, Theme.ON_SURFACE_VARIANT);
            label.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 8));
            label.setGravity(Gravity.CENTER);
            item.addView(label);
            View indicator = new View(this);
            indicator.setBackground(Ui.round(Theme.PRIMARY, Theme.R_PILL, this));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 3));
            indicator.setLayoutParams(ilp);
            indicator.setVisibility(View.INVISIBLE);
            item.addView(indicator);
            item.setTag(new Object[]{label, indicator});
            item.setOnClickListener(v -> switchTab(key));
            tabBar.addView(item);
        }
        root.addView(tabBar);

        // 内容
        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 日志
        logPanel = buildLogPanel();
        root.addView(logPanel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 62)));
        return root;
    }

    private View buildLogPanel() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Theme.SURFACE_CONTAINER);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 6));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = Ui.text(this, "运行日志", Theme.LABEL, Theme.ON_SURFACE_FAINT);
        label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(label);
        TextView toggle = Ui.text(this, "展开", Theme.LABEL, Theme.PRIMARY);
        toggle.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), 0, Ui.dp(this, 2));
        head.addView(toggle);
        box.addView(head);

        logView = Ui.mono(this, "", Theme.MONO);
        logView.setTextColor(Theme.ON_SURFACE_VARIANT);
        logView.setMaxLines(2);
        logView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        box.addView(logView);

        head.setOnClickListener(v -> {
            logExpanded = !logExpanded;
            toggle.setText(logExpanded ? "收起" : "展开");
            logView.setMaxLines(logExpanded ? 14 : 2);
            ViewGroup.LayoutParams lp = logPanel.getLayoutParams();
            lp.height = Ui.dp(this, logExpanded ? 190 : 62);
            logPanel.setLayoutParams(lp);
        });
        return box;
    }

    // ---------------- tab ----------------

    private void switchTab(String key) {
        tab = key;
        for (int i = 0; i < tabBar.getChildCount(); i++) {
            View item = tabBar.getChildAt(i);
            Object[] tags = (Object[]) item.getTag();
            TextView label = (TextView) tags[0];
            View indicator = (View) tags[1];
            String[] keys = {"control", "status", "cast", "tools"};
            boolean on = keys[i].equals(key);
            label.setTextColor(on ? Theme.ON_SURFACE : Theme.ON_SURFACE_VARIANT);
            label.setTypeface(Typeface.create(on ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
            indicator.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        }

        Page page = pages.get(key);
        if (page == null) return;
        // 停掉上一个页面的定时器（之前写成了对新页调 onHide，旧页 ticker 一直跑）
        if (currentPage != null) currentPage.onHide();
        currentPage = page;

        View v = pageViews.get(key);
        if (v == null) {
            v = page.build();
            pageViews.put(key, v);
        }
        if (scroll == null) {
            scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            content.addView(scroll, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        // 页面 View 被缓存复用，必须先脱离上一个父容器，否则 addView 会抛 already has a parent
        scroll.removeAllViews();
        if (v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
        scroll.addView(v);
        page.onShow();
        scroll.scrollTo(0, 0);
    }

    // ---------------- PageHost ----------------

    @Override public Context ctx() { return this; }

    @Override public Activity activity() { return this; }

    @Override public PjctlClient pj() { return client; }

    @Override public Remote adb() { return remote; }

    @Override public boolean hasPj() { return client != null; }

    @Override public boolean hasAdb() { return remote.ready(); }

    @Override public MouseController mouse() { return mouse; }

    @Override
    public void log(final String s) {
        ui.post(() -> {
            logBuf.append(s).append('\n');
            if (logBuf.length() > 14000) logBuf.delete(0, 6000);
            if (logView != null) logView.setText(logBuf.toString());
        });
    }

    @Override
    public void toast(String s) {
        ui.post(() -> Toast.makeText(this, s, Toast.LENGTH_SHORT).show());
    }

    @Override
    public void runPj(String label, String cmd, String params) {
        runPj(label, cmd, params, null);
    }

    @Override
    public void runPj(String label, String cmd, String params, final ResultSink sink) {
        if (client == null) { toast("先连接投影仪"); return; }
        log("→ " + label);
        pool.execute(() -> {
            try {
                String r = client.call(cmd, params);
                log("✓ " + label + (r == null || r.length() == 0 ? "" : " : " + r)
                        + "  [" + cmd + (params == null ? "" : " " + params) + "]");
                ui.post(() -> { if (sink != null) sink.onResult(label, r, true); });
            } catch (Exception e) {
                final String msg = e.getMessage();
                log("✗ " + label + " : " + msg);
                ui.post(() -> {
                    toast(msg == null ? "命令失败" : msg);
                    if (sink != null) sink.onResult(label, msg, false);
                });
            }
        });
    }

    @Override
    public void runPjTask(String label, final PjTask task, final ResultSink sink) {
        if (client == null) {
            toast("先连接投影仪");
            return;
        }
        log("→ " + label);
        pool.execute(() -> {
            String text;
            boolean ok;
            try {
                text = task.run(client);
                ok = true;
            } catch (Exception e) {
                text = e.getMessage() == null ? e.toString() : e.getMessage();
                ok = false;
            }
            final String t = text;
            final boolean o = ok;
            log((o ? "✓ " : "✗ ") + label + " : " + (t == null ? "" : t.replace('\n', ' ')));
            ui.post(() -> sink.onResult(label, t, o));
        });
    }

    @Override
    public void runPjBatch(String label, String[][] cmds, BatchSink sink) {
        if (client == null) {
            toast("先连接投影仪");
            final String[] empty = new String[cmds.length];
            ui.post(() -> sink.onDone(empty));
            return;
        }
        log("→ " + label);
        pool.execute(() -> {
            final String[] out = new String[cmds.length];
            int ok = 0;
            for (int i = 0; i < cmds.length; i++) {
                try {
                    out[i] = client.call(cmds[i][0], cmds[i][1]);
                    if (out[i] != null) ok++;
                } catch (Exception e) {
                    out[i] = null;
                }
            }
            final int okCount = ok;
            log("✓ " + label + " : " + okCount + "/" + cmds.length);
            ui.post(() -> sink.onDone(out));
        });
    }

    @Override
    public void runAdb(String label, AdbTask task, ResultSink sink) {
        log("→ " + label);
        pool.execute(() -> {
            String text;
            boolean ok;
            try {
                if (!remote.ready()) remote.connect(ipHost, ADB_PORT);
                text = task.run(remote);
                ok = true;
            } catch (Exception e) {
                text = e.getMessage() == null ? e.toString() : e.getMessage();
                ok = false;
            }
            final String t = text;
            final boolean o = ok;
            log((o ? "✓ " : "✗ ") + label + " : " + (t == null ? "" : t.replace('\n', ' ')));
            ui.post(() -> sink.onResult(label, t, o));
        });
    }

    @Override
    public void toggleMouseMode(final ResultSink sink) {
        long now = System.currentTimeMillis();
        if (now - lastMouseToggle < 1500) {
            // 防抖期内点了也要有回执，别静默吞掉
            toast("正在切换鼠标模式，请稍等…");
            return;
        }
        lastMouseToggle = now;

        if (mouse.isOn()) {
            mouse.disable();
            ui.post(() -> sink.onResult("鼠标模式", "已关闭，指针叠加层隐藏", true));
            return;
        }
        log("→ 开启鼠标模式");
        pool.execute(() -> {
            try {
                mouse.enable(ipHost, ADB_PORT);
                final String text = "指针已开启 " + mouse.posText();
                log("✓ " + text);
                ui.post(() -> sink.onResult("鼠标模式", text, true));
            } catch (Exception e) {
                final String msg = "开启失败：" + e.getMessage();
                log("✗ " + msg);
                ui.post(() -> sink.onResult("鼠标模式", msg, false));
            }
        });
    }

    // ---------------- 连接 ----------------

    private void showConnectDialog() {
        LinearLayout box = Ui.column(this);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), 0);
        final EditText ip = Ui.input(this, "投影仪 IP", android.text.InputType.TYPE_CLASS_TEXT);
        ip.setText(ipHost);
        box.addView(ip);
        View gap = new View(this);
        gap.setLayoutParams(new LinearLayout.LayoutParams(1, Ui.dp(this, 10)));
        box.addView(gap);
        final EditText port = Ui.numberInput(this, "端口");
        port.setText("8080");
        box.addView(port);

        // 发现的设备列表（可点击，点了直接填 IP 并连接）
        TextView foundTitle = Ui.text(this, "发现的设备（点击连接）", Theme.LABEL, Theme.PRIMARY);
        foundTitle.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 4));
        box.addView(foundTitle);

        ScrollView listScroll = new ScrollView(this);
        LinearLayout.LayoutParams lslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 160));
        listScroll.setLayoutParams(lslp);
        foundList = Ui.column(this);
        listScroll.addView(foundList);
        box.addView(listScroll);
        refreshFoundList();

        // 进对话框就自动扫一次
        box.postDelayed(() -> discover(), 300);

        new AlertDialog.Builder(this)
                .setTitle("连接投影仪")
                .setView(box)
                .setNegativeButton("取消", null)
                .setNeutralButton("重新扫描", (d, w) -> discover())
                .setPositiveButton("连接", (d, w) -> {
                    int p;
                    try {
                        p = Integer.parseInt(port.getText().toString().trim());
                    } catch (Exception e) {
                        p = PjctlClient.DEFAULT_PORT;
                    }
                    connect(ip.getText().toString().trim(), p);
                })
                .show();
    }

    private void connect(final String ip, final int port) {
        ipHost = ip;
        client = new PjctlClient(ip, port);
        setChip("连接中…", Theme.WARNING);
        log("→ 连接 " + ip + ":" + port);
        pool.execute(() -> {
            try {
                final String name = client.call("CONFIG_GET_PRODUCT_NAME", null);
                final String sn = client.call("CONFIG_GET_PJ_SNO", "1");
                deviceName = name;
                deviceSn = sn;
                log("✓ 已连接 " + ip + " · " + name + " · " + sn);
                ui.post(() -> {
                    setChip(name + " · " + ip, Theme.SUCCESS);
                    // 连上之后让当前页重跑一次 onShow：控制页会在这里把鼠标模式打开
                    if (currentPage != null) currentPage.onShow();
                });
            } catch (Exception e) {
                client = null;
                final String msg = e.getMessage();
                log("✗ 连接失败 : " + msg);
                ui.post(() -> {
                    setChip("连接失败", Theme.ERROR);
                    toast(msg == null ? "连接失败" : msg);
                });
            }
        });
    }

    private void setChip(String text, int color) {
        if (statusChip == null) return;
        statusChip.setText(text);
        statusChip.setTextColor(color == Theme.SUCCESS ? Theme.ON_SURFACE : color);
        statusChip.setBackground(Ui.roundStroke(Theme.SURFACE_CONTAINER_HIGH,
                color == Theme.SUCCESS ? Theme.SUCCESS : Theme.OUTLINE, Theme.R_PILL, this));
    }

    public void refreshTop() {
        if (client == null) setChip("未连接", Theme.ON_SURFACE_FAINT);
        else setChip(deviceName.length() == 0 ? "已连接" : deviceName
                + (remote.ready() ? " · ADB" : ""), Theme.SUCCESS);
    }

    // ---------------- mDNS ----------------

    private void discover() {
        log("→ 发现：mDNS + TCP 子网扫描");
        foundHosts.clear();
        foundNames.clear();
        refreshFoundList();
        final NsdManager nsd = (NsdManager) getSystemService(Context.NSD_SERVICE);
        if (nsd != null) {
            final String[] types = {"_http._tcp.", "_adb._tcp."};
            for (final String type : types) {
                NsdManager.DiscoveryListener dl = new NsdManager.DiscoveryListener() {
                    public void onStartDiscoveryFailed(String s, int e) { log("发现启动失败 " + s + " err=" + e); }
                    public void onStopDiscoveryFailed(String s, int e) { }
                    public void onDiscoveryStarted(String s) { log("mDNS 发现中 " + s); }
                    public void onDiscoveryStopped(String s) { }
                    public void onServiceFound(NsdServiceInfo info) {
                        resolve(nsd, info, type);
                    }
                    public void onServiceLost(NsdServiceInfo info) { }
                };
                nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, dl);
            }
        }
        startTcpSweep();
        toast("正在扫描局域网…");
    }

    // ---------------- TCP 子网扫描（比 mDNS 更快、更可靠） ----------------

    private void startTcpSweep() {
        if (scanning) return;
        scanning = true;
        refreshFoundList(); // 立即把空态从"未发现"刷新成"正在扫描"
        final String prefix = localSubnetPrefix();
        final int self = selfLastOctet();
        if (prefix == null) {
            scanning = false;
            refreshFoundList();
            log("无法确定本机子网，仅依赖 mDNS");
            return;
        }
        log("→ 扫描 " + prefix + "1-254 :8080（32 并发）");
        for (int i = 1; i <= 254; i++) {
            if (i == self) continue;
            final String host = prefix + i;
            sweepPending.incrementAndGet();
            scanPool.execute(() -> {
                try {
                    if (!portOpen(host, 8080)) return;
                    if (!probeIsProjector(host)) return;
                    ui.post(() -> {
                        if (!foundHosts.contains(host)) {
                            foundHosts.add(host);
                            foundNames.put(host, "投影仪");
                        }
                        refreshFoundList();
                    });
                    final String name = probeProductName(host);
                    if (name != null && name.length() > 0) {
                        ui.post(() -> {
                            foundNames.put(host, name);
                            refreshFoundList();
                        });
                    }
                } finally {
                    if (sweepPending.decrementAndGet() == 0) {
                        scanning = false;
                        ui.post(() -> {
                            log("扫描完成，共发现 " + foundHosts.size() + " 台");
                            refreshFoundList();
                        });
                    }
                }
            });
        }
    }

    /** 本机 WiFi 的 /24 子网前缀（a.b.c.）；拿不到就用默认主机所在网段。 */
    private String localSubnetPrefix() {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                int ip = wm.getConnectionInfo().getIpAddress();
                if (ip != 0) {
                    int a = ip & 0xff, b = (ip >> 8) & 0xff, c = (ip >> 16) & 0xff;
                    return a + "." + b + "." + c + ".";
                }
            }
        } catch (Throwable t) { }
        int last = PjctlClient.DEFAULT_HOST.lastIndexOf('.');
        return last > 0 ? PjctlClient.DEFAULT_HOST.substring(0, last + 1) : null;
    }

    private int selfLastOctet() {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                int ip = wm.getConnectionInfo().getIpAddress();
                if (ip != 0) return (ip >> 24) & 0xff;
            }
        } catch (Throwable t) { }
        return -1;
    }

    private boolean portOpen(String host, int port) {
        java.net.Socket s = new java.net.Socket();
        try {
            s.connect(new java.net.InetSocketAddress(host, port), 350);
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            try { s.close(); } catch (Exception e) { }
        }
    }

    /** 端口开着还可能是 NAS/路由器，用 pjctl 的 401 Digest 质询确认是真投影仪。 */
    private boolean probeIsProjector(String host) {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(
                    "http://" + host + ":8080/api/pjctl").openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(700);
            c.setReadTimeout(1200);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            java.io.OutputStream os = c.getOutputStream();
            os.write("{}".getBytes("UTF-8"));
            os.flush();
            os.close();
            int code = c.getResponseCode();
            String ww = c.getHeaderField("WWW-Authenticate");
            return code == 401 && ww != null && ww.contains("Secret Zone");
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private String probeProductName(String host) {
        try {
            return new PjctlClient(host, 8080).call("CONFIG_GET_PRODUCT_NAME", null);
        } catch (Exception e) {
            return null;
        }
    }

    private void resolve(final NsdManager nsd, final NsdServiceInfo info, final String type) {
        nsd.resolveService(info, new NsdManager.ResolveListener() {
            public void onResolveFailed(NsdServiceInfo i, int e) { log("解析失败 " + i.getServiceName() + " err=" + e); }
            public void onServiceResolved(NsdServiceInfo i) {
                String host = i.getHost() == null ? "?" : i.getHost().getHostAddress();
                int port = i.getPort();
                String name = i.getServiceName() == null ? "" : i.getServiceName();
                log("发现 " + name + " → " + host + ":" + port + " (" + type + ")");
                if (host == null || "?".equals(host) || host.length() == 0) return;
                // 只收私有网段，过滤无关 mDNS 服务
                if (!(host.startsWith("192.168.") || host.startsWith("10.")
                        || host.startsWith("172.16.") || host.startsWith("172.17.")
                        || host.startsWith("172.18.") || host.startsWith("172.19.")
                        || host.startsWith("172.20.") || host.startsWith("172.21.")
                        || host.startsWith("172.22.") || host.startsWith("172.23.")
                        || host.startsWith("172.24.") || host.startsWith("172.25.")
                        || host.startsWith("172.26.") || host.startsWith("172.27.")
                        || host.startsWith("172.28.") || host.startsWith("172.29.")
                        || host.startsWith("172.30.") || host.startsWith("172.31."))) {
                    return;
                }
                final String h = host;
                ui.post(() -> {
                    foundHosts.add(h);
                    // mDNS 服务名（如 adb-xxx）优先级低：只有 TCP 扫描还没填名字时才用，
                    // 避免把投影仪型号（HB76）这种更友好的名字覆盖掉。
                    if (name != null && name.length() > 0 && !foundNames.containsKey(h)) {
                        foundNames.put(h, name);
                    }
                    refreshFoundList();
                });
            }
        });
    }

    /** 把发现的设备渲染成可点击列表。 */
    private void refreshFoundList() {
        if (foundList == null) return;
        foundList.removeAllViews();
        if (foundHosts.isEmpty()) {
            String msg = scanning
                    ? "正在扫描局域网（mDNS + TCP 1-254）…"
                    : "未发现设备（确认投影仪已开机并连同一 WiFi）";
            TextView empty = Ui.text(this, msg, Theme.LABEL, Theme.ON_SURFACE_FAINT);
            empty.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            foundList.addView(empty);
            return;
        }
        for (final String host : foundHosts) {
            String name = foundNames.get(host);
            String label = (name != null && name.length() > 0 ? name + " · " : "") + host;
            Button b = Ui.secondary(this, label);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
            lp.bottomMargin = Ui.dp(this, 4);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> connectFound(host));
            foundList.addView(b);
        }
    }

    private void connectFound(String host) {
        ipHost = host;
        connect(host, PjctlClient.DEFAULT_PORT);
        toast("正在连接 " + host);
    }

    // ---------------- 投屏 ----------------

    @Override
    public void startCast() {
        if (CastState.get().running) { toast("已经在投屏了"); return; }
        final int[] src = castSourceSize();
        log("→ 准备投屏 " + src[0] + "x" + src[1]);
        pool.execute(() -> {
            try {
                if (!remote.ready()) remote.connect(ipHost, ADB_PORT);
                // 恢复投影仪本机横屏（避免残留旋转让接收端等比算错），再拉起接收端
                remote.exec("settings put system user_rotation 0; settings put system accelerometer_rotation 0");
                remote.exec("am start -n com.dsh.receiver/.MainActivity");
                Thread.sleep(900);
            } catch (Exception e) {
                log("拉起接收端失败（" + e.getMessage() + "），请在投影仪上手动打开接收端");
            }
            ui.post(() -> requestProjection(ipHost, src[0], src[1], src[2]));
        });
    }

    private int[] castSourceSize() {
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        int sw = dm.widthPixels > 0 ? dm.widthPixels : 1080;
        int sh = dm.heightPixels > 0 ? dm.heightPixels : 1920;
        int longSide = Math.max(sw, sh);
        float k = longSide > 1920 ? 1920f / longSide : 1f;
        int w = Math.max(160, Math.round(sw * k));
        int h = Math.max(160, Math.round(sh * k));
        int baseDpi = dm.densityDpi > 0 ? dm.densityDpi : 320;
        int dpi = Math.max(120, Math.round(baseDpi * k));
        return new int[]{w - (w % 2), h - (h % 2), dpi};
    }

    private void requestProjection(String host, int w, int h, int dpi) {
        castHost = host;
        castW = w;
        castH = h;
        castDpi = dpi;
        try {
            MediaProjectionManager mpm =
                    (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAST);
        } catch (Exception e) {
            toast("拉起投屏授权失败: " + e.getMessage());
        }
    }

    @Override
    public void stopCast() {
        try { stopService(new Intent(this, CastService.class)); } catch (Exception ignored) { }
        CastState.get().state = "已停止";
        toast("投屏已停止");
        log("✓ 投屏已停止");
        // 关掉投影仪端的接收器界面，让它回到投屏前的画面
        runAdb("关闭投影仪投屏接收", new AdbTask() {
            public String run(Remote r) throws Exception {
                r.exec("am force-stop com.dsh.receiver");
                return "投影仪已回到投屏前的界面";
            }
        }, new ResultSink() {
            public void onResult(String label, String text, boolean ok) {
                log((ok ? "✓ " : "✗ ") + text);
            }
        });
    }

    @Override public boolean casting() { return CastState.get().running; }

    @Override
    public String castStatusText() {
        return "状态: " + CastState.get().state
                + "\n已发帧: " + CastState.get().frames + "  约 " + (CastState.get().sentBytes / 1024) + " KB"
                + "\n推流: " + castW + "x" + castH + " @" + castDpi + "dpi（手机原比例）"
                + "\n目标: " + castHost + ":" + CastService.PORT;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_CAST) return;
        if (res != RESULT_OK || data == null) {
            log("投屏授权被取消");
            toast("投屏授权被取消");
            return;
        }
        Intent i = new Intent(this, CastService.class);
        i.putExtra("resultCode", res);
        i.putExtra("data", data);
        i.putExtra("host", castHost);
        i.putExtra("w", castW);
        i.putExtra("h", castH);
        i.putExtra("dpi", castDpi);
        try {
            android.app.Activity.class.getMethod("startForegroundService", Intent.class).invoke(this, i);
        } catch (Exception e) {
            startService(i);
        }
        log("✓ 投屏已启动 " + castW + "x" + castH + " → " + castHost);
        toast("投屏中");
    }

    @Override
    protected void onDestroy() {
        for (Page p : pages.values()) {
            try { p.onHide(); } catch (Exception ignored) { }
        }
        currentPage = null;
        pool.shutdownNow();
        super.onDestroy();
    }
}
