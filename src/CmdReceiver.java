package com.doubao.cambrian;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** adb shell am broadcast -a com.doubao.cambrian.CMD --es op send --ei id 42 --ei val 2 */
public class CmdReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String op = i.getStringExtra("op");
        if (op == null) op = "state";
        PopService s = PopService.instance;
        if (s == null) {
            c.startService(new Intent(c, PopService.class));
            PopService.log("CMD " + op + " (service starting)");
            return;
        }
        switch (op) {
            case "connect": s.connectAsync(i.getStringExtra("mode") == null ? "ch6" : i.getStringExtra("mode")); break;
            case "probe": s.probe(); break;
            case "sdp": s.sdp(); break;
            case "aux": s.auxTest(); break;
            case "rose": s.launchRose(); break;
            case "iquery": s.injectQuery(); break;
            case "inject": s.inject(i.getStringExtra("hex")); break;
            case "iset": s.injectSet(i.getIntExtra("id", -1), i.getIntExtra("val", -1)); break;
            case "dump": {
                StringBuilder sb = new StringBuilder("STATE DUMP");
                for (java.util.Map.Entry<Integer, Integer> e : s.state.entrySet())
                    sb.append(String.format(" %02x=%d", e.getKey(), e.getValue()));
                PopService.log(sb.toString());
                break;
            }
            case "query": s.queryState(); break;
            case "send": {
                int id = i.getIntExtra("id", -1);
                int val = i.getIntExtra("val", -1);
                PopService.log("CMD send id=0x" + Integer.toHexString(id) + " val=" + val);
                s.set(id, val);
                break;
            }
            case "raw": {
                String hex = i.getStringExtra("hex");
                PopService.log("CMD raw " + hex);
                s.raw(hex);
                break;
            }
            case "state": PopService.log("CMD state connected=" + s.connected()); break;
            default: PopService.log("CMD unknown " + op);
        }
    }
}
