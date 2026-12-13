package com.dsh.ef52;

import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * 通过 Shizuku（uid 2000 shell）执行 adb 级命令。
 * 没有 Shizuku 时全部调用会抛异常，调用方需要先 available()/hasPermission() 判断。
 */
public class ShizukuRunner {

    public static final int REQ_CODE = 3001;

    public static boolean available() {
        try {
            return rikka.shizuku.Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean hasPermission() {
        try {
            return rikka.shizuku.Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void request() {
        try {
            rikka.shizuku.Shizuku.requestPermission(REQ_CODE);
        } catch (Throwable ignored) {
        }
    }

    public static int uid() {
        try {
            return rikka.shizuku.Shizuku.getUid();
        } catch (Throwable t) {
            return -1;
        }
    }

    public static String state() {
        if (!available()) return "Shizuku 未运行（需安装并启动 Shizuku）";
        if (!hasPermission()) return "Shizuku 已连接，未授权";
        return "Shizuku 已授权，uid=" + uid();
    }

    /** 执行一条 shell 命令，返回合并后的输出。 */
    public static String exec(String cmd) throws Exception {
        Process p = rikka.shizuku.Shizuku.newProcess(new String[]{"sh", "-c", cmd}, null, null);
        StringBuilder sb = new StringBuilder();
        readInto(p.getInputStream(), sb);
        readInto(p.getErrorStream(), sb);
        int code = p.waitFor();
        return "exit=" + code + (sb.length() == 0 ? "" : "\n" + sb.toString().trim());
    }

    private static void readInto(InputStream is, StringBuilder sb) throws Exception {
        BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        String line;
        while ((line = br.readLine()) != null) sb.append(line).append('\n');
        br.close();
    }
}
