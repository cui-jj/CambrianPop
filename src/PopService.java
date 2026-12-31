package com.doubao.cambrian;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

public class PopService extends Service implements Spp.Listener {

    public static final String TAG = Spp.TAG;
    public static volatile PopService instance;

    /** 一条日志：最新的在列表最前面 */
    public static class Entry {
        public final String time;
        public final int id;       // -1 = 系统/TX 消息
        public final String raw;
        public final String parse;
        Entry(String time, int id, String raw, String parse) {
            this.time = time; this.id = id; this.raw = raw; this.parse = parse;
        }
    }

    public static final java.util.List<Entry> LOG = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final int LOG_CAP = 300;
    /** 日志总开关：关闭后 log()/logState() 直接返回，不占内存、不落盘、界面不再滚动 */
    public static volatile boolean logging = true;
    public static final String PREF_LOG = "ui_log_on";
    public static volatile String firmware = "";
    public static volatile android.content.Context ctx;
    private Spp spp;
    private volatile boolean autoShown;
    private final Handler h = new Handler(Looper.getMainLooper());
    private static final int[] QUERY_IDS = {0x01,0x07,0x08,0x09,0x0c,0x0d,0x0e,0x12,0x2a,0x2b,0x2c,0x2d,0x2e,0x33};

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        ctx = getApplicationContext();
        logging = getSharedPreferences("cbpop", MODE_PRIVATE).getBoolean(PREF_LOG, true);
        spp = new Spp();
        spp.setListener(this);
        startForeground(1, buildNotification());
        IntentFilter f = new IntentFilter();
        f.addAction("android.bluetooth.device.action.ACL_CONNECTED");
        f.addAction("android.bluetooth.device.action.ACL_DISCONNECTED");
        f.addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED");
        f.addAction("android.bluetooth.device.action.UUID");
        f.addAction("android.bluetooth.adapter.action.STATE_CHANGED");
        registerReceiver(btReceiver, f);
        registerReceiver(hookReceiver, new IntentFilter(Bridge.ACT_RX));
        startBridge();
        Spp.init(this);
        log("device: " + (Spp.isValidMac(Spp.MAC) ? Spp.MAC : "未找到 CAMBRIAN 配对设备"));
        detectAlreadyConnected();
        armWatchdog();
        h.postDelayed(keepAlive, 3000);
        log("service created");
    }

    /** 挂下一次看门狗闹钟：进程若被杀死，闹钟到点由 WatchdogReceiver 拉起本服务 */
    private void armWatchdog() {
        try {
            android.app.AlarmManager am =
                    (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
            Intent w = new Intent(this, WatchdogReceiver.class);
            int fl = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) fl |= android.app.PendingIntent.FLAG_IMMUTABLE;
            android.app.PendingIntent pi =
                    android.app.PendingIntent.getBroadcast(this, 0, w, fl);
            am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + 15 * 60_000L, pi);
        } catch (Throwable ignored) {}
    }

    /** 判断某个蓝牙设备是不是本 App 要控制的耳机：先比地址，地址未解析时比名字 */
    private static boolean isOurDevice(android.bluetooth.BluetoothDevice d) {
        if (d == null) return false;
        if (Spp.isValidMac(Spp.MAC)) return Spp.MAC.equalsIgnoreCase(d.getAddress());
        try {
            String n = d.getName();
            if (n == null) return false;
            String up = n.toUpperCase();
            return up.contains("CAMBRIAN") || up.contains("ROSESELSA");
        } catch (Throwable t) { return false; }
    }

    /** 服务启动时耳机可能早已连上，此时不会有连接广播，需要主动查一次 */
    private void detectAlreadyConnected() {
        try {
            android.bluetooth.BluetoothAdapter ad = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (ad == null || !ad.isEnabled()) return;
            ad.getProfileProxy(this, new android.bluetooth.BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int profile, android.bluetooth.BluetoothProfile proxy) {
                    try {
                        for (android.bluetooth.BluetoothDevice d : proxy.getConnectedDevices()) {
                            if (isOurDevice(d)) {
                                devConnected = true;
                                log("already connected at service start");
                                connectAsync("ch6");
                                notifyState();
                                break;
                            }
                        }
                        ad.closeProfileProxy(profile, proxy);
                    } catch (Throwable ignored) {}
                }
                @Override public void onServiceDisconnected(int profile) {}
            }, android.bluetooth.BluetoothProfile.A2DP);
        } catch (Throwable ignored) {}
    }

    private android.app.PendingIntent act(String op, int id, int val, int req) {
        Intent i = new Intent(this, PopService.class).putExtra("op", op);
        if (id >= 0) i.putExtra("id", id).putExtra("val", val);
        i.setData(android.net.Uri.parse("cbpop://" + op + "/" + id + "/" + val));
        int fl = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) fl |= android.app.PendingIntent.FLAG_IMMUTABLE;
        return Build.VERSION.SDK_INT >= 26
                ? android.app.PendingIntent.getForegroundService(this, req, i, fl)
                : android.app.PendingIntent.getService(this, req, i, fl);
    }

    private String noiseName() {
        Integer v = state.get(0x09);
        if (v == null) return "未知";
        switch (v) { case 1: return "降噪"; case 4: return "风噪"; case 2: return "普通";
            case 3: return "通透"; default: return "未知"; }
    }

    private String transName() {
        Integer v = state.get(0x2D);
        if (v == null) return "";
        switch (v) { case 5: return "标准通透"; case 3: return "人声通透";
            case 1: return "舒适通透"; default: return ""; }
    }

    private String eqName() {
        Integer v = state.get(0x2A);
        if (v == null) return "";
        switch (v) { case 0: return "HIFI"; case 1: return "POP"; case 2: return "ROCK";
            default: return ""; }
    }

    private boolean gameOn() { Integer g = state.get(0x0E); return g != null && g == 1; }

    private Notification buildNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        boolean link = connected();
        Integer bat = state.get(0x0C);
        boolean lowBat = bat != null && bat <= 20;
        boolean multi = state.get(0x2B) != null && state.get(0x2B) == 4;
        String title;
        if (!link) title = "Cambrian 未连接 · 点按重连";
        else if (lowBat) title = "⚠ 低电量 " + bat + "% · Cambrian";
        else title = "Cambrian 已连接" + (bat != null ? "  ·  " + bat + "%" : "");
        StringBuilder sub = new StringBuilder(noiseName());
        Integer nmv = state.get(0x09);
        if (nmv != null && nmv == 3 && !transName().isEmpty()) sub.append(" · ").append(transName());
        if (!eqName().isEmpty()) sub.append(" · ").append(eqName());
        sub.append(" · 游戏").append(gameOn() ? "开" : "关");
        if (multi) sub.append(" · 多点");

        Notification.InboxStyle big = new Notification.InboxStyle();
        big.addLine("噪声模式：" + noiseName());
        if (nmv != null && nmv == 3) big.addLine("通透档位：" + transName());
        if (!eqName().isEmpty()) big.addLine("调音：" + eqName());
        big.addLine("游戏模式：" + (gameOn() ? "开" : "关"));
        big.addLine(multi ? "多点连接：开" : "多点连接：关");
        if (bat != null) big.addLine("电量：" + bat + "%");
        big.setSummaryText(link ? "点按展开面板 · 按钮可直接切换" : "等待耳机连接");

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "cb") : new Notification.Builder(this);
        boolean overlay = overlayOk();
        if (!overlay) title = "⚠ 悬浮窗权限未开启 · 弹窗无法显示";
        b.setContentTitle(title)
                .setContentText(link ? sub.toString() : "监听 ROSESELSA CAMBRIAN")
                .setSmallIcon(R.drawable.ic_stat_cb)
                .setStyle(big)
                .setOngoing(true)
                .setShowWhen(false)
                .setContentIntent(overlay ? act("popnow", -1, 0, 100) : overlaySettingsIntent(106));
        if (lowBat || !overlay) b.setColor(Ui.ORANGE);

        if (!overlay) {
            // 权限被收回：通知只引导去授权，不再放控制按钮
            b.addAction(android.R.drawable.ic_menu_revert, "去授权", overlaySettingsIntent(107));
            b.addAction(android.R.drawable.ic_menu_more, "面板", act("popnow", -1, 0, 104));
        } else if (link) {
            // 降噪按钮在 降噪→风噪→普通→通透 之间循环
            b.addAction(android.R.drawable.ic_menu_revert, "降噪·循环", act("ncycle", -1, 0, 101));
            b.addAction(android.R.drawable.ic_media_play,
                    gameOn() ? "游戏关" : "游戏开", act("gtoggle", -1, 0, 103));
            b.addAction(android.R.drawable.ic_menu_more, "面板", act("popnow", -1, 0, 104));
        } else {
            // 断连时不发任何控制指令，只保留重连与打开面板
            b.addAction(android.R.drawable.ic_menu_rotate, "重连", act("sconn", -1, 0, 105));
            b.addAction(android.R.drawable.ic_menu_more, "面板", act("popnow", -1, 0, 104));
        }
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("cb", "Cambrian 耳机控制",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        return b.build();
    }

    /** 状态变化时刷新常驻通知（合并 250ms 内的多次变化） */
    private void notifyState() {
        h.removeCallbacks(notifyTask);
        h.postDelayed(notifyTask, 250);
    }

    private final Runnable notifyTask = () -> {
        try {
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(1, buildNotification());
        } catch (Throwable ignored) {}
    };

    private final BroadcastReceiver btReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if ("android.bluetooth.adapter.action.STATE_CHANGED".equals(a)) {
                // 蓝牙开关切换时不会给每个设备发 ACL_DISCONNECTED，这里主动复位
                autoShown = false;
                devConnected = false;
                try { if (spp != null) spp.close(); } catch (Throwable ignored) {}
                hidePopup();
                notifyState();
            }
            android.bluetooth.BluetoothDevice d = i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE);
            String mac = d == null ? "?" : d.getAddress();
            log("BT " + a + " " + mac);
            if ("android.bluetooth.device.action.UUID".equals(a)) {
                android.os.Parcelable[] us = i.getParcelableArrayExtra("android.bluetooth.device.extra.UUID");
                if (us != null) {
                    StringBuilder sb = new StringBuilder("SDP uuids:");
                    for (android.os.Parcelable u : us) sb.append(" ").append(u.toString());
                    log(sb.toString());
                }
            }
            if (isOurDevice(d)) {
                boolean up = a.endsWith("ACL_CONNECTED")
                        || ("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED".equals(a)
                            && i.getIntExtra("android.bluetooth.profile.extra.STATE", -1) == 2);
                if (up) devConnected = true;
                if (up && !autoShown) {
                    autoShown = true;
                    popupTimeout = 25000;
                    log("auto popup trigger");
                    connectAsync("ch6");                // 先尝试本 App 独立连接
                    h.postDelayed(() -> {
                        if (spp != null && spp.isConnected()) {
                            hidePopup(); buildPopup();  // 独立通道可用，无需 RoseLink
                        } else {
                            connectAsync("ch6");        // 独立通道重试，仍不依赖 RoseLink
                            h.postDelayed(() -> {
                                if (spp == null || !spp.isConnected()) connectAsync("ch6");
                                h.postDelayed(() -> { hidePopup(); buildPopup(); }, 4000);
                            }, 4000);
                        }
                    }, 6000);
                } else if (a.endsWith("ACL_DISCONNECTED")) {
                    autoShown = false;
                    devConnected = false;
                    hidePopup();
                    notifyState();
                }
            }
        }
    };

    public void connectAsync() { connectAsync("ch6"); }

    public void connectAsync(final String mode) {
        new Thread(() -> {
            for (int i = 0; i < 5; i++) {
                if (spp.connectVia(mode)) { queryState(); return; }
                try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
            }
        }, "cb-connect").start();
    }

    /** 依次尝试各种连接方式，找出能通的那条 */
    public void probe() {
        new Thread(() -> {
            spp.probeSdp();
            try { Thread.sleep(2500); } catch (InterruptedException ignored) {}
            String[] modes = {"uuid", "insecure", "ch6", "spp1101", "ch5", "ch3"};
            for (String m : modes) {
                log("---- probe " + m + " ----");
                if (spp.connectVia(m)) {
                    log("PROBE OK: " + m);
                    queryState();
                    return;
                }
                try { Thread.sleep(800); } catch (InterruptedException ignored) {}
            }
            log("PROBE all failed");
        }, "cb-probe").start();
    }

    private volatile boolean devConnected;

    /** 耳机在线期间保持通道可用，并定期刷新通知里的状态 */
    private final Runnable keepAlive = new Runnable() {
        @Override public void run() {
            if (devConnected) {
                if (spp != null && spp.isConnected()) injectQuery();
                else connectAsync("ch6");
            }
            notifyState();
            h.postDelayed(this, 20000);
        }
    };

    /** 自动发现耳机：按名称 -> 逐个试探 ch6 私有通道 */
    public void autoDetect() {
        new Thread(() -> {
            if (Spp.init(this)) {
                log("设备已识别（按名称）：" + Spp.MAC);
                connectAsync("ch6");
                return;
            }
            log("按名称未识别到耳机，开始逐设备探测 ch6 …");
            String found = spp.autoDetect();
            if (found != null) {
                log("设备已识别（通道探测）：" + found);
                connectAsync("ch6");
            } else {
                log("未找到耳机控制通道，请确认耳机已配对并开机");
            }
            notifyState();
        }, "cb-detect").start();
    }

    public void queryState() { spp.query(QUERY_IDS); }

    /** 通知栏降噪按钮：降噪→风噪→普通→通透 循环 */
    private void cycleNoise() {
        int[] order = {1, 4, 2, 3};
        Integer cur = state.get(0x09);
        int idx = 0;
        for (int i = 0; i < order.length; i++) {
            if (cur != null && order[i] == cur) { idx = i; break; }
        }
        applySet(0x09, order[(idx + 1) % order.length]);
    }

    public void sdp() { new Thread(() -> spp.probeSdp(), "cb-sdp").start(); }

    // ================= Xposed 桥接 =================

    /** 把指令交给 RoseLink 进程里已鉴权的通道去发 */
    public void inject(String hex) {
        new Thread(() -> {
            // 优先走本 App 自己的 SPP 连接（脱离 RoseLink 独立运行）
            if (spp != null && spp.isConnected()) {
                if (spp.writeRaw(Bridge.unhex(hex))) return;
            }
            // 通道断了就当场重连，保证弹窗/通知随时可操作
            if (spp != null && devConnected) {
                log("reconnect for tx");
                if (spp.connectVia("ch6")) {
                    try { Thread.sleep(300); } catch (InterruptedException ignored) {}
                    if (spp.writeRaw(Bridge.unhex(hex))) return;
                }
            }
            java.io.PrintWriter w = bridgeOut;
            for (int i = 0; i < 30 && w == null; i++) {
                try { Thread.sleep(200); } catch (InterruptedException ignored) {}
                w = bridgeOut;
            }
            if (w == null) { log("no channel (spp/bridge both down)"); return; }
            try {
                synchronized (w) { w.println(hex); w.flush(); }
                log("BRIDGE -> " + hex);
            } catch (Exception e) { log("bridge write fail " + e); }
        }, "cb-tx").start();
    }

    private volatile java.io.PrintWriter bridgeOut;
    private volatile boolean bridgeRunning;

    private void startBridge() {
        if (bridgeRunning) return;
        bridgeRunning = true;
        Thread t = new Thread(() -> {
            while (bridgeRunning) {
                try {
                    java.net.Socket s = new java.net.Socket();
                    s.connect(new java.net.InetSocketAddress("127.0.0.1", Bridge.PORT), 3000);
                    s.setTcpNoDelay(true);
                    bridgeOut = new java.io.PrintWriter(s.getOutputStream(), true);
                    log("bridge connected");
                    java.io.BufferedReader br = new java.io.BufferedReader(
                            new java.io.InputStreamReader(s.getInputStream()));
                    String line;
                    while ((line = br.readLine()) != null) {
                        int sp = line.indexOf(' ');
                        if (sp < 0) continue;
                        String kind = line.substring(0, sp), data = line.substring(sp + 1);
                        if ("rx".equals(kind)) { onHookBytes(data); }
                        else log("HOOK " + data);
                    }
                    bridgeOut = null;
                    log("bridge closed");
                } catch (Exception e) {
                    bridgeOut = null;
                }
                try { Thread.sleep(2000); } catch (InterruptedException ignored) { return; }
            }
        }, "cb-bridge");
        t.setDaemon(true);
        t.start();
    }

    public void injectQuery() { inject(Spp.hex(Spp.queryFrame(QUERY_IDS))); }

    public void injectSet(int id, int val) {
        String frame = Spp.hex(Spp.setFrame(id, val));
        logState(id, val, Bridge.unhex(frame),
                Decode.idName(id) + " = " + Decode.valLabel(id, val) + "（值 " + val + "）  → 下发");
        inject(frame);
        // 设置后补一次批量查询：既回读真实值，也促使 RoseLink 界面同步
        h.postDelayed(this::injectQuery, 900);
    }

    /** 清空内存日志与落盘日志文件 */
    public void clearLogs() {
        LOG.clear();
        try {
            java.io.File f = new java.io.File(ctx != null ? ctx.getFilesDir() : new java.io.File("/sdcard"), "cbpop.log");
            if (f.exists()) f.delete();
        } catch (Exception ignored) {}
    }

    /** 拉起 RoseLink，让它完成杰理鉴权 */
    public void launchRose() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(Bridge.TARGET);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                log("launch RoseLink");
            } else log("RoseLink not installed");
        } catch (Exception e) { log("launch fail " + e); }
    }

    private final BroadcastReceiver hookReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String kind = i.getStringExtra("kind");
            String data = i.getStringExtra("data");
            if ("rx".equals(kind)) {
                onHookBytes(data);
            } else {
                log("HOOK " + data);
            }
        }
    };

    private final java.io.ByteArrayOutputStream hookAcc = new java.io.ByteArrayOutputStream();

    /** 把旁听到的字节切成 00dd 帧并解析 */
    private void onHookBytes(String hex) {
        try {
            byte[] b = Bridge.unhex(hex);
            hookAcc.write(b, 0, b.length);
            byte[] d = hookAcc.toByteArray();
            int i = 0, consumed = 0;
            while (i + 3 <= d.length) {
                if ((d[i] & 0xff) != 0xdd || d[i + 1] != 0x00) { i++; continue; }
                int len = d[i + 2] & 0xff;
                if (i + 3 + len + 1 > d.length) break;   // 3头 + payload + 1尾(AA)
                if (len == 2) {
                    int id = d[i + 3] & 0xff, val = d[i + 4] & 0xff;
                    state.put(id, val);
                    pending.remove(id);
                    byte[] fr = slice(d, i, 3 + len + 1);
                    logState(id, val, fr, Decode.idName(id) + " = " + Decode.valLabel(id, val) + "（值 " + val + "）");
                    refreshPopup();
                } else if (len == 4 && (d[i + 3] & 0xff) == 0x0c) {
                    int bat = d[i + 6] & 0xff;
                    state.put(0x0C, bat);
                    pending.remove(0x0C);
                    byte[] fr = slice(d, i, 3 + len + 1);
                    logState(0x0C, bat, fr, "电量 = " + bat + "%");
                    refreshPopup();
                } else if (len == 4 && (d[i + 3] & 0xff) == 0x0d) {
                    StringBuilder sb = new StringBuilder();
                    for (int k = i + 4; k < i + 7; k++) sb.append((char) d[k]);
                    byte[] fr = slice(d, i, 3 + len + 1);
                    firmware = sb.toString();
                    logState(0x0D, -1, fr, "固件版本 = " + sb);
                }
                i += 3 + len + 1;
                consumed = i;
            }
            if (consumed > 0) {
                byte[] rest = new byte[d.length - consumed];
                System.arraycopy(d, consumed, rest, 0, rest.length);
                hookAcc.reset();
                hookAcc.write(rest, 0, rest.length);
            }
            if (hookAcc.size() > 8192) hookAcc.reset();
        } catch (Exception ignored) {}
    }

    private static byte[] slice(byte[] src, int from, int len) {
        byte[] r = new byte[len];
        System.arraycopy(src, from, r, 0, len);
        return r;
    }

    public final java.util.concurrent.ConcurrentHashMap<Integer, Integer> state =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 已下发但尚未被耳机回包确认的字段：id -> 下发前的旧值（null 表示原本无值） */
    private final java.util.concurrent.ConcurrentHashMap<Integer, Integer> pending =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.ArrayList<android.widget.TextView> allChips = new java.util.ArrayList<>();

    // ================= 弹窗 =================
    private android.view.View popView;
    private android.widget.TextView popStatus;
    private final java.util.ArrayList<android.widget.TextView> ancBtns = new java.util.ArrayList<>();
    private final java.util.ArrayList<android.widget.TextView> eqBtns = new java.util.ArrayList<>();
    private final java.util.ArrayList<android.widget.TextView> transBtns = new java.util.ArrayList<>();
    private android.widget.TextView transLabel;
    private android.widget.TextView gameBtn;

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    public void showPopup() { h.post(this::buildPopup); }

    private final Runnable autoHide = this::hidePopup;
    private long popupTimeout = 25000;

    /** 每次与弹窗交互后重置自动隐藏倒计时，避免操作到一半被关掉 */
    private void renewAutoHide() {
        h.removeCallbacks(autoHide);
        h.postDelayed(autoHide, popupTimeout);
    }

    /**
     * 下发设置：先乐观刷新界面，登记旧值；1.5s 内若耳机没有回包确认，回退到旧值。
     */
    private void applySet(int id, int val) {
        if (!connected()) { connectAsync("ch6"); return; }
        Integer old = state.get(id);
        pending.put(id, old);
        injectSet(id, val);
        state.put(id, val);
        refreshPopup();
        h.postDelayed(() -> {
            if (pending.remove(id) != null) {
                if (old != null) state.put(id, old); else state.remove(id);
                log("设置未被耳机确认，已回退: " + Decode.idName(id));
                refreshPopup();
            }
        }, 1500);
    }

    public void hidePopup() {
        // 必须在主线程同步移除，否则排队执行的移除会把随后新建的卡片一起删掉
        if (Looper.myLooper() == Looper.getMainLooper()) doHide();
        else h.post(this::doHide);
    }

    private void doHide() {
        h.removeCallbacks(autoHide);
        if (popView != null) {
            try {
                ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).removeView(popView);
            } catch (Exception ignored) {}
            popView = null;
        }
    }

    private android.widget.TextView chip(String text, int id, int val,
                                         java.util.ArrayList<android.widget.TextView> group) {
        android.widget.TextView t = Ui.chip(this, text);
        t.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            renewAutoHide();
            applySet(id, val);
        });
        group.add(t);
        allChips.add(t);
        return t;
    }

    private void buildPopup() {
        if (popView != null) return;
        android.view.WindowManager wm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);

        // 透明容器：只有卡片区域接收触摸，卡片外的手势照常传给桌面
        android.widget.FrameLayout scrim = new android.widget.FrameLayout(this);
        scrim.setBackgroundColor(0x00000000);

        android.widget.LinearLayout card = new android.widget.LinearLayout(this);
        card.setOrientation(android.widget.LinearLayout.VERTICAL);
        card.setBackground(Ui.round(Ui.CARD, 24));
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        android.widget.FrameLayout.LayoutParams clp = new android.widget.FrameLayout.LayoutParams(
                -1, -2, android.view.Gravity.BOTTOM);
        clp.setMargins(dp(12), 0, dp(12), dp(24));
        card.setLayoutParams(clp);
        card.setClickable(true);

        // 头部：渐变图标徽章 + 标题/副标题 + 圆形关闭钮
        android.widget.LinearLayout head = new android.widget.LinearLayout(this);
        head.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);

        android.widget.FrameLayout badge = new android.widget.FrameLayout(this);
        badge.setBackground(Ui.gradient(Ui.PRIMARY, Ui.PRIMARY_D, 14));
        android.widget.FrameLayout.LayoutParams bp =
                new android.widget.FrameLayout.LayoutParams(dp(44), dp(44));
        bp.setMargins(0, 0, dp(12), 0);
        badge.setLayoutParams(bp);
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.ic_stat_cb);
        android.widget.FrameLayout.LayoutParams llp =
                new android.widget.FrameLayout.LayoutParams(dp(28), dp(28), android.view.Gravity.CENTER);
        badge.addView(logo, llp);
        head.addView(badge);

        android.widget.LinearLayout titleCol = new android.widget.LinearLayout(this);
        titleCol.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.widget.TextView title = new android.widget.TextView(this);
        title.setText("ROSESELSA CAMBRIAN");
        title.setTextSize(16f);
        title.setTextColor(Ui.TEXT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        android.widget.TextView sub = new android.widget.TextView(this);
        sub.setText("寒武纪 · 头戴降噪耳机");
        sub.setTextSize(11f);
        sub.setTextColor(Ui.MUTED);
        titleCol.addView(title);
        titleCol.addView(sub);
        head.addView(titleCol, new android.widget.LinearLayout.LayoutParams(0, -2, 1f));

        android.widget.TextView close = new android.widget.TextView(this);
        close.setText("✕");
        close.setTextSize(16f);
        close.setTextColor(Ui.SUB);
        close.setGravity(android.view.Gravity.CENTER);
        close.setBackground(Ui.round(Ui.SURFACE, 15));
        android.widget.LinearLayout.LayoutParams cp =
                new android.widget.LinearLayout.LayoutParams(dp(30), dp(30));
        close.setLayoutParams(cp);
        close.setOnClickListener(v -> hidePopup());
        head.addView(close);
        card.addView(head);

        // 状态胶囊：绿=已连接 / 橙=未连接，点按重连
        popStatus = new android.widget.TextView(this);
        popStatus.setTextSize(13f);
        popStatus.setGravity(android.view.Gravity.CENTER_VERTICAL);
        popStatus.setPadding(dp(14), dp(11), dp(14), dp(11));
        android.widget.LinearLayout.LayoutParams spp =
                new android.widget.LinearLayout.LayoutParams(-1, -2);
        spp.topMargin = dp(14);
        popStatus.setLayoutParams(spp);
        popStatus.setOnClickListener(v -> { connectAsync("ch6"); h.postDelayed(this::injectQuery, 2500); });
        card.addView(popStatus);

        card.addView(label("噪声控制"));
        android.widget.LinearLayout r1 = new android.widget.LinearLayout(this);
        ancBtns.clear();
        allChips.clear();
        r1.addView(chip("降噪", 0x09, 1, ancBtns));
        r1.addView(chip("风噪", 0x09, 4, ancBtns));
        r1.addView(chip("普通", 0x09, 2, ancBtns));
        r1.addView(chip("通透", 0x09, 3, ancBtns));
        card.addView(r1);

        transLabel = label("通透模式");
        card.addView(transLabel);
        android.widget.LinearLayout r1b = new android.widget.LinearLayout(this);
        transBtns.clear();
        r1b.addView(chip("标准通透", 0x2D, 5, transBtns));
        r1b.addView(chip("人声通透", 0x2D, 3, transBtns));
        r1b.addView(chip("舒适通透", 0x2D, 1, transBtns));
        card.addView(r1b);

        card.addView(label("超级大师调音"));
        android.widget.LinearLayout r2 = new android.widget.LinearLayout(this);
        eqBtns.clear();
        r2.addView(chip("HIFI", 0x2A, 0, eqBtns));
        r2.addView(chip("POP", 0x2A, 1, eqBtns));
        r2.addView(chip("ROCK", 0x2A, 2, eqBtns));
        card.addView(r2);

        card.addView(label("低延迟"));
        android.widget.LinearLayout r3 = new android.widget.LinearLayout(this);
        gameBtn = chip("游戏模式", 0x0E, 1, new java.util.ArrayList<>());
        gameBtn.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            renewAutoHide();
            Integer cur = state.get(0x0E);
            int nv = (cur != null && cur == 1) ? 0 : 1;
            applySet(0x0E, nv);
        });
        r3.addView(gameBtn);
        android.widget.TextView q = chip("刷新状态", 0, 0, new java.util.ArrayList<>());
        q.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            renewAutoHide();
            injectQuery();
        });
        allChips.add(q);
        r3.addView(q);
        card.addView(r3);

        card.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == android.view.MotionEvent.ACTION_UP) renewAutoHide();
            return false;
        });

        scrim.addView(card);

        android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams();
        lp.type = android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        lp.flags = android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        lp.format = android.graphics.PixelFormat.TRANSLUCENT;
        lp.width = -1;
        lp.height = -2;
        lp.gravity = android.view.Gravity.BOTTOM;
        try {
            wm.addView(scrim, lp);
            popView = scrim;
            log("popup shown");
            injectQuery();
            refreshPopup();
            h.removeCallbacks(autoHide);
            h.postDelayed(autoHide, popupTimeout);
        } catch (Exception e) {
            log("popup fail " + e);
        }
    }

    private android.widget.TextView label(String s) {
        return Ui.section(this, s);
    }

    private void refreshPopup() {
        h.post(() -> {
            notifyState();
            if (popView == null) return;
            Integer bat = state.get(0x0C);
            boolean link = connected();
            popStatus.setText((link ? "● 已连接" : "● 未连接 · 点此重连")
                    + (link && bat != null ? "    电量 " + bat + "%" : ""));
            if (link) {
                popStatus.setBackground(Ui.round(0xFFE7F6EF, 14));
                popStatus.setTextColor(Ui.GREEN);
            } else {
                popStatus.setBackground(Ui.round(0xFFFDEFE4, 14));
                popStatus.setTextColor(Ui.ORANGE);
            }
            paint(ancBtns, 0x09, new int[]{1, 4, 2, 3});
            paint(eqBtns, 0x2A, new int[]{0, 1, 2});
            // 通透模式仅在噪声控制选中「通透」时有意义
            Integer nm = state.get(0x09);
            boolean transOn = nm != null && nm == 3;
            transLabel.setVisibility(transOn ? android.view.View.VISIBLE : android.view.View.GONE);
            for (android.widget.TextView t : transBtns)
                t.setVisibility(transOn ? android.view.View.VISIBLE : android.view.View.GONE);
            paint(transBtns, 0x2D, new int[]{5, 3, 1});
            Integer g = state.get(0x0E);
            boolean on = g != null && g == 1;
            Ui.paint(gameBtn, on);
            gameBtn.setText(on ? "游戏模式  开" : "游戏模式  关");
            // 断连时操作芯片置灰禁用，避免向死通道下发
            float a = link ? 1f : 0.45f;
            for (android.widget.TextView t : allChips) {
                t.setAlpha(a);
                t.setEnabled(link);
            }
        });
    }

    private void paint(java.util.ArrayList<android.widget.TextView> g, int id, int[] vals) {
        Integer cur = state.get(id);
        for (int i = 0; i < g.size(); i++) {
            boolean sel = cur != null && cur == vals[i];
            Ui.paint(g.get(i), sel);
        }
    }

    /** 先开 ch5 再开 ch6，验证是否只要求通道存在 */
    public void auxTest() {
        new Thread(() -> {
            spp.openAux(5);
            try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
            if (spp.connectVia("ch6")) {
                try { Thread.sleep(800); } catch (InterruptedException ignored) {}
                queryState();
            }
        }, "cb-aux").start();
    }

    public boolean set(int id, int val) { return spp.set(id, val); }

    public boolean raw(String hex) {
        try {
            byte[] b = new byte[hex.length() / 2];
            for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
            return spp.send(b);
        } catch (Exception e) { log("raw parse fail " + e); return false; }
    }

    public boolean connected() { return spp != null && spp.isConnected(); }

    /** 悬浮窗（弹窗）权限是否仍被授予；清数据/系统回收后会变成 false */
    private boolean overlayOk() {
        if (Build.VERSION.SDK_INT >= 23) {
            try { return android.provider.Settings.canDrawOverlays(this); }
            catch (Throwable t) { return false; }
        }
        return true;
    }

    /** 跳转系统悬浮窗授权页的 PendingIntent */
    private android.app.PendingIntent overlaySettingsIntent(int req) {
        Intent o = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:" + getPackageName()));
        o.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int fl = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) fl |= android.app.PendingIntent.FLAG_IMMUTABLE;
        return android.app.PendingIntent.getActivity(this, req, o, fl);
    }

    @Override public void onFrame(byte[] chunk) {
        onHookBytes(Spp.hex(chunk));
    }

    @Override public void onState(String state) { log("STATE " + state); }

    private static String stamp() {
        return new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date());
    }

    private static void appendFile(String line) {
        try {
            java.io.File dir = ctx != null ? ctx.getFilesDir() : new java.io.File("/sdcard");
            java.io.File f = new java.io.File(dir, "cbpop.log");
            java.io.FileWriter w = new java.io.FileWriter(f, true);
            w.write(line + "\n");
            w.close();
            if (f.length() > 400000) {
                java.io.FileWriter t = new java.io.FileWriter(f, false);
                t.write(line + "\n");
                t.close();
            }
        } catch (Exception ignored) {}
    }

    /** 系统 / 普通消息（始终记一条，保留历史） */
    public static void log(String s) {
        Log.i(TAG, s);
        if (!logging) return;   // 日志总开关关闭：不进内存池、不落盘，界面也就不会再滚动
        Entry e = new Entry(stamp(), -1, "", s);
        LOG.add(0, e);
        trim();
        appendFile(stamp() + " " + s);
    }

    /** 状态/指令条目：同 ID 同值去重（内存与落盘都不重复记），值变化才留一条历史 */
    public static void logState(int id, int val, byte[] frame, String parseLabel) {
        if (!logging) return;
        String raw = frame != null ? Spp.hex(frame) : "";
        Entry e = new Entry(stamp(), id, raw, parseLabel);
        boolean same = false;
        for (Entry x : LOG) {
            if (x.id == id) {
                if (x.parse.equals(e.parse)) same = true;
                break;
            }
        }
        if (same) return;
        LOG.add(0, e);
        trim();
        appendFile(e.time + " RAW  " + raw + "  →  " + parseLabel);
    }

    private static void trim() {
        while (LOG.size() > LOG_CAP) LOG.remove(LOG.size() - 1);
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        // 每次被 startForegroundService 拉起都必须再次 startForeground，否则 5s 后系统抛异常杀进程
        try { startForeground(1, buildNotification()); } catch (Throwable ignored) {}
        armWatchdog();
        if (i != null) {
            String op = i.getStringExtra("op");
            if ("pop".equals(op)) { launchRose(); h.postDelayed(this::buildPopup, 9000); }
            else if ("popnow".equals(op)) {
                // 从通知点开时通道可能已断，先确保连上再弹，保证按钮立刻可用
                if (spp == null || !spp.isConnected()) connectAsync("ch6");
                popupTimeout = 60000;   // 手动从通知打开，停留更久
                hidePopup();
                h.postDelayed(this::buildPopup, 900);
            }
            else if ("gtoggle".equals(op)) applySet(0x0E, gameOn() ? 0 : 1);
            else if ("ncycle".equals(op)) cycleNoise();
            else if ("hide".equals(op)) hidePopup();
            else if ("iquery".equals(op)) injectQuery();
            else if ("iset".equals(op)) injectSet(i.getIntExtra("id", -1), i.getIntExtra("val", -1));
            else if ("sconn".equals(op)) connectAsync("ch6");
            else if ("detect".equals(op)) autoDetect();
            else if ("sdisc".equals(op)) { if (spp != null) spp.close(); }
            else if ("clear".equals(op)) clearLogs();
        }
        return START_STICKY;
    }
    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onTaskRemoved(Intent rootIntent) {
        // 用户在最近任务划掉本 App 时，不跟随销毁，重新拉起自己保活
        try {
            Intent s = new Intent(this, PopService.class).putExtra("op", "boot");
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(s);
            else startService(s);
        } catch (Throwable ignored) {}
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        try { unregisterReceiver(btReceiver); } catch (Exception ignored) {}
        if (spp != null) spp.close();
        // 退出进程时清掉落盘日志，避免长期累积
        try {
            java.io.File f = new java.io.File(getFilesDir(), "cbpop.log");
            if (f.exists()) f.delete();
        } catch (Exception ignored) {}
        instance = null;
        super.onDestroy();
    }
}
