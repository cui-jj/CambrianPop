package com.doubao.cambrian;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Set;
import java.util.UUID;

/** 弱水 ROSESELSA CAMBRIAN 的 SPP 控制通道 (RFCOMM ch6, "Private COM") */
public class Spp {
    public static final String TAG = "CBPOP";

    /** 耳机蓝牙地址：不再硬编码，启动时按配对设备名自动识别，并可手动覆盖 */
    public static volatile String MAC = "";

    private static final String PREF = "cbpop";
    private static final String KEY_MAC = "device_mac";
    /** 设备名匹配片段（大写比较），换同款耳机也能识别 */
    private static final String[] NAME_HINTS = {"CAMBRIAN", "ROSESELSA", "弱水"};

    public static final UUID UUID_CTL = UUID.fromString("0000feea-0000-1000-8000-00805f9b34fb");

    /**
     * 解析耳机地址：已缓存 > 手动保存 > 按名称扫描已配对设备。
     * @param c 可为 null（只用蓝牙适配器，不读写配置）
     * @return 是否已拿到有效地址
     */
    public static synchronized boolean init(Context c) {
        if (isValidMac(MAC)) return true;
        if (c != null) {
            try {
                String s = prefs(c).getString(KEY_MAC, "");
                if (isValidMac(s)) { MAC = s; Log.i(TAG, "device from prefs: " + MAC); return true; }
            } catch (Throwable t) { Log.w(TAG, "prefs read failed: " + t); }
        }
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null) { Log.w(TAG, "no bluetooth adapter"); return false; }
            Set<BluetoothDevice> bonded = ad.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice d : bonded) {
                    String n = d.getName();
                    if (n == null || !matchesName(n)) continue;
                    MAC = d.getAddress();
                    if (c != null) save(c, MAC);
                    Log.i(TAG, "device resolved by name: " + n + " " + MAC);
                    return true;
                }
            }
        } catch (Throwable t) { Log.w(TAG, "scan failed: " + t); }
        return false;
    }

    /** 手动指定耳机地址（主界面/广播命令用），会持久化 */
    public static synchronized void setMac(Context c, String mac) {
        if (!isValidMac(mac)) return;
        MAC = mac.toUpperCase();
        if (c != null) save(c, MAC);
    }

    /** 连接成功后把实际可用的地址记下来，作为下次的首选 */
    static synchronized void remember(Context c) {
        if (c != null && isValidMac(MAC)) save(c, MAC);
    }

    /**
     * 自动发现：逐个尝试已配对设备的私有通道 ch6，能建立连接的即认定为耳机。
     * 只在按名称匹配失败时使用——同款耳机改名、或用的是通用蓝牙名时需要它。
     * @return 找到的地址，未找到返回 null
     */
    public synchronized String autoDetect() {
        if (isConnected()) return MAC;
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null || !ad.isEnabled()) { state("蓝牙未开启"); return null; }
        Set<BluetoothDevice> bonded = ad.getBondedDevices();
        if (bonded == null || bonded.isEmpty()) { state("没有已配对设备"); return null; }
        try { ad.cancelDiscovery(); } catch (Throwable ignored) {}

        java.util.List<BluetoothDevice> byName = new java.util.ArrayList<>();
        java.util.List<BluetoothDevice> others = new java.util.ArrayList<>();
        for (BluetoothDevice d : bonded) {
            String n = null;
            try { n = d.getName(); } catch (Throwable ignored) {}
            if (n != null && matchesName(n)) byName.add(d); else others.add(d);
        }
        java.util.List<BluetoothDevice> order = new java.util.ArrayList<>(byName);
        order.addAll(others);
        state("自动发现：共 " + order.size() + " 个已配对设备");

        for (BluetoothDevice d : order) {
            String addr = d.getAddress();
            String n = null;
            try { n = d.getName(); } catch (Throwable ignored) {}
            state("尝试 " + addr + (n == null ? "" : " (" + n + ")") + " ch6 …");
            if (probeChannel(d, 6, 4000)) {
                MAC = addr;
                remember(PopService.ctx);
                state("找到耳机控制通道：" + addr);
                return MAC;
            }
        }
        state("自动发现失败：没有设备开放 ch6 私有通道");
        return null;
    }

    private static boolean matchesName(String n) {
        String up = n.toUpperCase();
        for (String hint : NAME_HINTS) {
            if (up.contains(hint.toUpperCase())) return true;
        }
        return false;
    }

    /** 在限定时间内尝试连接某个通道，成功即立即关闭并返回 true（不占用主通道） */
    private boolean probeChannel(final BluetoothDevice d, final int ch, long timeoutMs) {
        final BluetoothSocket[] holder = new BluetoothSocket[1];
        final boolean[] ok = {false};
        Thread t = new Thread(() -> {
            try {
                BluetoothSocket s = (BluetoothSocket) d.getClass()
                        .getMethod("createRfcommSocket", int.class).invoke(d, ch);
                holder[0] = s;
                s.connect();
                ok[0] = true;
            } catch (Throwable ignored) {}
        }, "cb-ch-probe");
        t.setDaemon(true);
        t.start();
        try { t.join(timeoutMs); } catch (InterruptedException ignored) {}
        if (!ok[0] && holder[0] != null) {
            try { holder[0].close(); } catch (Throwable ignored) {}  // 打断阻塞的 connect
            try { t.join(1200); } catch (InterruptedException ignored) {}
        }
        if (ok[0] && holder[0] != null) {
            try { holder[0].close(); } catch (Throwable ignored) {}
        }
        return ok[0];
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static void save(Context c, String mac) {
        try { prefs(c).edit().putString(KEY_MAC, mac).apply(); } catch (Throwable ignored) {}
    }

    public static boolean isValidMac(String m) {
        return m != null && m.length() == 17 && m.indexOf(':') > 0;
    }

    private BluetoothSocket sock;
    private OutputStream out;
    private InputStream in;
    private Thread reader;
    private volatile boolean running;
    private final Object writeLock = new Object();

    public interface Listener {
        void onFrame(byte[] frame);
        void onState(String state);
    }

    private Listener listener;

    public void setListener(Listener l) { this.listener = l; }

    public boolean isConnected() { return sock != null && sock.isConnected() && running; }

    public synchronized boolean connect() { return connectVia("ch6"); }

    /** mode: uuid | insecure | ch6 | ch5 | ch3 */
    public synchronized boolean connectVia(String mode) {
        if (isConnected()) return true;
        close();
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null || !ad.isEnabled()) { state("bluetooth off"); return false; }
            if (!init(PopService.ctx)) { state("no CAMBRIAN device"); return false; }
            ad.cancelDiscovery();
            BluetoothDevice dev = ad.getRemoteDevice(MAC);
            state("connecting via " + mode + "...");
            switch (mode) {
                case "insecure":
                    sock = dev.createInsecureRfcommSocketToServiceRecord(UUID_CTL);
                    break;
                case "ch6":
                    sock = (BluetoothSocket) dev.getClass()
                            .getMethod("createRfcommSocket", int.class).invoke(dev, 6);
                    break;
                case "ch5":
                    sock = (BluetoothSocket) dev.getClass()
                            .getMethod("createRfcommSocket", int.class).invoke(dev, 5);
                    break;
                case "ch3":
                    sock = (BluetoothSocket) dev.getClass()
                            .getMethod("createRfcommSocket", int.class).invoke(dev, 3);
                    break;
                case "spp1101":
                    sock = dev.createRfcommSocketToServiceRecord(
                            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb"));
                    break;
                default:
                    sock = dev.createRfcommSocketToServiceRecord(UUID_CTL);
            }
            sock.connect();
            out = sock.getOutputStream();
            in = sock.getInputStream();
            running = true;
            reader = new Thread(this::readLoop, "cb-spp-read");
            reader.setDaemon(true);
            reader.start();
            remember(PopService.ctx);   // 连接成功即认定该地址可用，下次优先用它
            state("connected via " + mode);
            return true;
        } catch (Exception e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            Log.e(TAG, "connect fail(" + mode + "): " + c);
            state("fail[" + mode + "]: " + c.getMessage());
            close();
            return false;
        }
    }

    private BluetoothSocket aux;

    /** 先占住杰理 ch5 通道，再连私有 ch6 */
    public synchronized boolean openAux(int channel) {
        try {
            if (aux != null) { try { aux.close(); } catch (Exception ignored) {} }
            if (!init(PopService.ctx)) { PopService.log("AUX fail: no device"); return false; }
            BluetoothDevice dev = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(MAC);
            aux = (BluetoothSocket) dev.getClass()
                    .getMethod("createRfcommSocket", int.class).invoke(dev, channel);
            aux.connect();
            PopService.log("AUX ch" + channel + " connected");
            return true;
        } catch (Exception e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            PopService.log("AUX ch" + channel + " fail: " + c.getMessage());
            aux = null;
            return false;
        }
    }

    /** 主动 SDP 查询，看看耳机到底广播了哪些服务 */
    public void probeSdp() {
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (!init(PopService.ctx)) { state("no CAMBRIAN device"); return; }
            BluetoothDevice dev = ad.getRemoteDevice(MAC);
            android.os.ParcelUuid[] us = dev.getUuids();
            if (us != null) {
                StringBuilder sb = new StringBuilder("cached uuids:");
                for (android.os.ParcelUuid u : us) sb.append(" ").append(u.getUuid());
                state(sb.toString());
            } else state("cached uuids: null");
            boolean ok = dev.fetchUuidsWithSdp();
            state("fetchUuidsWithSdp started=" + ok);
        } catch (Exception e) {
            state("sdp fail " + e.getMessage());
        }
    }

    private void readLoop() {
        byte[] buf = new byte[2048];
        try {
            while (running) {
                int n = in.read(buf);
                if (n < 0) break;
                if (n == 0) continue;
                byte[] chunk = new byte[n];
                System.arraycopy(buf, 0, chunk, 0, n);
                // 交给统一的分帧器处理（与 hook 旁听走同一套解析）
                if (listener != null) listener.onFrame(chunk);
            }
        } catch (Exception e) {
            Log.w(TAG, "read end: " + e);
        }
        running = false;
        state("disconnected");
    }

    private static int indexOfHeader(byte[] d, int from) {
        for (int i = from; i + 1 < d.length; i++) {
            if (d[i] == 0x00 && (d[i + 1] & 0xff) == 0xdd) return i;
        }
        return -1;
    }

    /** 发送 FF 00 <len:1字节> <payload> AA （抓包实证：末尾 FC 是 RFCOMM 校验位，不属于数据） */
    public boolean send(byte[] payload) {
        if (!isConnected()) { state("not connected"); return false; }
        byte[] f = frame(payload);
        synchronized (writeLock) {
            try {
                out.write(f);
                out.flush();
                Log.i(TAG, "TX " + hex(f));
                PopService.log("TX " + hex(f));
                return true;
            } catch (Exception e) {
                Log.e(TAG, "write fail " + e);
                state("write fail: " + e.getMessage());
                return false;
            }
        }
    }

    public boolean set(int id, int val) { return send(new byte[]{(byte) id, (byte) val}); }

    /** 直接写一整帧（已含 FF 00 头与 AA 尾） */
    public boolean writeRaw(byte[] f) {
        if (!isConnected()) return false;
        synchronized (writeLock) {
            try {
                out.write(f);
                out.flush();
                PopService.log("SPP TX " + hex(f));
                return true;
            } catch (Exception e) {
                state("write fail: " + e.getMessage());
                return false;
            }
        }
    }

    /** 构造下行帧 FF 00 <len:1> <payload> AA */
    public static byte[] frame(byte[] payload) {
        byte[] f = new byte[3 + payload.length + 1];
        f[0] = (byte) 0xff; f[1] = 0x00;
        f[2] = (byte) (payload.length & 0xff);
        System.arraycopy(payload, 0, f, 3, payload.length);
        f[f.length - 1] = (byte) 0xaa;
        return f;
    }

    public static byte[] setFrame(int id, int val) {
        return frame(new byte[]{(byte) id, (byte) val});
    }

    public static byte[] queryFrame(int[] ids) {
        byte[] p = new byte[1 + ids.length];
        p[0] = (byte) 0xfa;
        for (int i = 0; i < ids.length; i++) p[i + 1] = (byte) ids[i];
        return frame(p);
    }

    public boolean query(int[] ids) {
        byte[] p = new byte[1 + ids.length];
        p[0] = (byte) 0xfa;
        for (int i = 0; i < ids.length; i++) p[i + 1] = (byte) ids[i];
        return send(p);
    }

    public void close() {
        running = false;
        try { if (in != null) in.close(); } catch (Exception ignored) {}
        try { if (out != null) out.close(); } catch (Exception ignored) {}
        try { if (sock != null) sock.close(); } catch (Exception ignored) {}
        sock = null; in = null; out = null;
    }

    private void state(String s) {
        Log.i(TAG, "STATE " + s);
        if (listener != null) listener.onState(s);
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
