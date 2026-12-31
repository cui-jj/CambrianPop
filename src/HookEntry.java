package com.doubao.cambrian;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import java.io.OutputStream;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 运行在 RoseLink(cn.ikaile.ruoshui.client) 进程内。
 * 复用它已完成杰理鉴权的 RFCOMM ch6 通道：
 *  - 捕获 BluetoothSocket 的输入/输出流
 *  - 接收弹窗 App 的 INJECT 广播 -> 写入指令
 *  - 被动旁听 read() 结果 -> 回传 RX 广播
 */
public class HookEntry implements IXposedHookLoadPackage {

    public static final String TARGET = "cn.ikaile.ruoshui.client";
    public static final String POP_PKG = "com.doubao.cambrian";
    public static final String ACT_INJECT = "com.doubao.cambrian.INJECT";
    public static final String ACT_RX = "com.doubao.cambrian.RX";

    private static volatile OutputStream ctlOut;
    private static volatile Context appCtx;
    private static volatile boolean receiverRegistered;
    private static volatile int dbg = 0;

    public static final int PORT = 47631;
    private static volatile java.io.PrintWriter client;
    private static volatile boolean serverStarted;

    private static void say(String s) {
        XposedBridge.log("[CBPOP] " + s);
        send("log", s);
    }

    private static void send(String kind, String data) {
        java.io.PrintWriter w = client;
        if (w != null) {
            try { w.println(kind + " " + data); w.flush(); } catch (Throwable ignored) {}
        }
    }

    /** 回环 socket 服务端：弹窗 App 主动连进来，双向收发 */
    private static void startServer() {
        if (serverStarted) return;
        serverStarted = true;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    java.net.ServerSocket ss = new java.net.ServerSocket();
                    ss.setReuseAddress(true);
                    ss.bind(new java.net.InetSocketAddress("127.0.0.1", PORT));
                    XposedBridge.log("[CBPOP] bridge server on " + PORT);
                    while (true) {
                        final java.net.Socket s = ss.accept();
                        s.setTcpNoDelay(true);
                        client = new java.io.PrintWriter(s.getOutputStream(), true);
                        send("log", "bridge client connected");
                        Thread rd = new Thread(new Runnable() {
                            @Override public void run() {
                                try {
                                    java.io.BufferedReader br = new java.io.BufferedReader(
                                            new java.io.InputStreamReader(s.getInputStream()));
                                    String line;
                                    while ((line = br.readLine()) != null) {
                                        final String h = line.trim();
                                        if (h.isEmpty()) continue;
                                        OutputStream o = ctlOut;
                                        if (o == null) { send("log", "no stream yet"); continue; }
                                        try {
                                            byte[] b = unhex(h);
                                            synchronized (HookEntry.class) { o.write(b); o.flush(); }
                                            send("log", "TX " + h);
                                        } catch (Throwable e) { send("log", "TX fail " + e); }
                                    }
                                } catch (Throwable ignored) {}
                                client = null;
                            }
                        }, "cb-bridge-rd");
                        rd.setDaemon(true);
                        rd.start();
                    }
                } catch (Throwable t) {
                    XposedBridge.log("[CBPOP] server fail " + t);
                }
            }
        }, "cb-bridge-srv");
        t.setDaemon(true);
        t.start();
    }

    private static int portOf(Object sock) {
        int p = Xp.getInt(sock, "mPort");
        if (p < 0) p = Xp.getInt(sock, "mPortNumber");
        return p;
    }

    private static String addrOf(Object sock) {
        Object d = Xp.getObj(sock, "mDevice");
        if (d instanceof BluetoothDevice) return ((BluetoothDevice) d).getAddress();
        return "";
    }

    private static boolean isCtl(Object sock) {
        if (!(sock instanceof BluetoothSocket) || portOf(sock) != 6) return false;
        String addr = addrOf(sock);
        // 地址已知就精确比对；未知则按设备名匹配，避免把地址写死在代码里
        if (Spp.isValidMac(Spp.MAC)) return Spp.MAC.equalsIgnoreCase(addr);
        try {
            Object d = Xp.getObj(sock, "mDevice");
            if (!(d instanceof BluetoothDevice)) return true;
            String n = ((BluetoothDevice) d).getName();
            if (n == null) return true;
            String up = n.toUpperCase();
            return up.contains("CAMBRIAN") || up.contains("ROSESELSA");
        } catch (Throwable t) { return true; }
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lp) throws Throwable {
        if (!TARGET.equals(lp.packageName)) return;
        if (lp.processName != null && !TARGET.equals(lp.processName)) return;
        XposedBridge.log("[CBPOP] module loaded into " + lp.processName);

        // 1. 拿 Application context 并注册指令接收器
        Xp.hook("android.app.Application", lp.classLoader, "onCreate",
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            appCtx = (Context) p.thisObject;
                            register(appCtx);
                            startServer();
                            say("hook ready in " + lp.processName);
                        } catch (Throwable t) {
                            XposedBridge.log(t);
                        }
                    }
                });

        // 2. 捕获控制通道输出流
        Xp.hook("android.bluetooth.BluetoothSocket", lp.classLoader,
                "getOutputStream", new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            if (isCtl(p.thisObject)) {
                                ctlOut = (OutputStream) p.getResult();
                                say("captured ch6 output stream");
                            }
                        } catch (Throwable ignored) {}
                    }
                });

        // 3. 捕获输入流并按其真实类型下钩（MIUI 实现类可能与 AOSP 不同）
        Xp.hook("android.bluetooth.BluetoothSocket", lp.classLoader,
                "getInputStream", new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            Object is = p.getResult();
                            if (is == null) return;
                            boolean ctl = isCtl(p.thisObject);
                            XposedBridge.log("[CBPOP] inputStream " + is.getClass().getName() + " ctl=" + ctl);
                            if (ctl) ctlIn = is;
                            hookStream(is.getClass());
                        } catch (Throwable t) {
                            XposedBridge.log("[CBPOP] getInputStream hook err " + t);
                        }
                    }
                });
    }

    private static final java.util.HashSet<String> hookedStreams = new java.util.HashSet<>();
    private static volatile Object ctlIn;

    private static void hookStream(Class<?> c) {
        synchronized (hookedStreams) {
            if (!hookedStreams.add(c.getName())) return;
        }
        XC_MethodHook cb = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Object r = p.getResult();
                    if (!(r instanceof Integer)) return;
                    int n = (Integer) r;
                    if (n <= 0) return;
                    byte[] b = (byte[]) p.args[0];
                    int off = p.args.length >= 3 ? (Integer) p.args[1] : 0;
                    byte[] copy = new byte[n];
                    System.arraycopy(b, off, copy, 0, n);
                    boolean mine = p.thisObject == ctlIn;
                    if (dbg < 20) {
                        dbg++;
                        send("log", "READ n=" + n + " ctl=" + mine + " " + hex(copy));
                    }
                    send("rx", hex(copy));
                } catch (Throwable ignored) {}
            }
        };
        int n = 0;
        XC_MethodHook cb1 = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Object r = p.getResult();
                    if (!(r instanceof Integer)) return;
                    int v = (Integer) r;
                    if (v < 0) return;
                    send("rx", String.format("%02x", v & 0xff));
                } catch (Throwable ignored) {}
            }
        };
        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
            if (!m.getName().equals("read")) continue;
            Class<?>[] ps = m.getParameterTypes();
            if (ps.length == 0) {
                if (m.getReturnType() != int.class) continue;
                Xp.hookMethod(m, cb1);      // 单字节 read()：帧头 00 走这里
                n++;
                XposedBridge.log("[CBPOP] hook read() " + m);
                continue;
            }
            if (ps[0] != byte[].class) continue;
            Xp.hookMethod(m, cb);
            n++;
            XposedBridge.log("[CBPOP] hook read " + m);
        }
        XposedBridge.log("[CBPOP] stream hooked " + c.getName() + " methods=" + n);
    }

    private static void register(Context c) {
        if (receiverRegistered) return;
        receiverRegistered = true;
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent i) {
                final String h = i.getStringExtra("hex");
                if (h == null || h.length() == 0) return;
                final OutputStream o = ctlOut;
                if (o == null) { send("log", "no stream yet"); return; }
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            byte[] b = unhex(h);
                            synchronized (HookEntry.class) { o.write(b); o.flush(); }
                            send("log", "INJECT ok " + h);
                        } catch (Throwable t) {
                            send("log", "INJECT fail " + t);
                        }
                    }
                }, "cb-inject").start();
            }
        };
        IntentFilter f = new IntentFilter(ACT_INJECT);
        try {
            // RoseLink targetSdk 36，Android 13+ 必须显式指定导出标志(2 = RECEIVER_EXPORTED)
            Xp.call(c, "registerReceiver", r, f, 2);
        } catch (Throwable t) {
            try { c.registerReceiver(r, f); } catch (Throwable t2) { say("register fail " + t2); }
        }
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    public static byte[] unhex(String s) {
        s = s.replaceAll("[^0-9a-fA-F]", "");
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}