package com.doubao.cambrian;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 清单注册的蓝牙接收器：即使本 App 进程已被系统/MIUI 杀掉，
 * 耳机回连或断开时系统仍会把广播送到这里，并拉起监听服务。
 * 运行期服务内的 btReceiver 只做状态刷新，真正的"死进程唤起"靠这个接收器。
 */
public class BtReceiver extends BroadcastReceiver {

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (a == null) return;
        Spp.init(c);
        android.bluetooth.BluetoothDevice d =
                i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE);
        if (!isTarget(d)) return;

        boolean connect = a.endsWith("ACL_CONNECTED")
                || ("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED".equals(a)
                    && i.getIntExtra("android.bluetooth.profile.extra.STATE", -1) == 2);
        boolean disconnect = a.endsWith("ACL_DISCONNECTED");
        // 连接、断开都拉起：连接时去重连弹窗，断开时刷新常驻通知状态
        if (connect || disconnect) startService(c);
    }

    /** 是否本 App 要控制的耳机：地址已解析比地址，否则比设备名 */
    private static boolean isTarget(android.bluetooth.BluetoothDevice d) {
        if (d == null) return false;
        if (Spp.isValidMac(Spp.MAC)) return Spp.MAC.equalsIgnoreCase(d.getAddress());
        try {
            String n = d.getName();
            if (n == null) return false;
            String up = n.toUpperCase();
            return up.contains("CAMBRIAN") || up.contains("ROSESELSA");
        } catch (Throwable t) { return false; }
    }

    static void startService(Context c) {
        try {
            Intent s = new Intent(c, PopService.class).putExtra("op", "boot");
            if (android.os.Build.VERSION.SDK_INT >= 26) c.startForegroundService(s);
            else c.startService(s);
        } catch (Throwable ignored) {}
    }
}
