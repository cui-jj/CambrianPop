package com.doubao.cambrian;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 看门狗：闹钟到点触发，若监听服务已死就重新拉起。
 * 由 PopService 每次启动时重新挂上下一次闹钟（15 分钟窗口）。
 */
public class WatchdogReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        BtReceiver.startService(c);
    }
}
