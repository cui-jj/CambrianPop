package com.doubao.cambrian;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean showRaw = false;
    private boolean logOpen = true;
    private boolean logRec = true;
    private LinearLayout statusBox;
    private LinearLayout historyBox;
    private LinearLayout logToolRow;
    private TextView historyTitle;
    private TextView rawChip;
    private TextView logChip;
    private TextView recChip;
    private TextView clearChip;
    private TextView logMiniHint;
    private TextView logHint;
    private TextView overlayChip;
    private TextView statusChip;
    private TextView deviceLabel;

    private static final String PREF = "cbpop";
    private static final String K_RAW = "ui_show_raw";
    private static final String K_LOG = "ui_log_open";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences sp = getSharedPreferences(PREF, Context.MODE_PRIVATE);
        showRaw = sp.getBoolean(K_RAW, false);
        logOpen = sp.getBoolean(K_LOG, true);
        logRec = sp.getBoolean(PopService.PREF_LOG, true);
        PopService.logging = logRec;

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(18), dp(18), dp(28));

        content.addView(hero());
        content.addView(actionRow());
        content.addView(toolsCard());
        content.addView(statusCard());
        content.addView(logCard());

        TextView foot = new TextView(this);
        foot.setText("CambrianPop · 独立控制面板，不依赖 RoseLink");
        foot.setTextSize(10f);
        foot.setTextColor(Ui.MUTED);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(18), 0, 0);
        content.addView(foot);

        sv.addView(content);
        setContentView(sv);

        Intent bs = new Intent(this, PopService.class).putExtra("op", "boot");
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(bs);
        else startService(bs);
        h.post(tick);
        h.postDelayed(() -> handle(getIntent()), 1200);
    }

    private int dp(float v) { return Ui.dp(this, v); }

    // ---------------- 顶部概览 ----------------
    private LinearLayout hero() {
        LinearLayout card = baseCard(20);
        card.setPadding(dp(18), dp(18), dp(18), dp(16));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        android.widget.FrameLayout badge = new android.widget.FrameLayout(this);
        badge.setBackground(Ui.gradient(Ui.PRIMARY, Ui.PRIMARY_D, 15));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(46), dp(46));
        bp.setMargins(0, 0, dp(13), 0);
        badge.setLayoutParams(bp);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_stat_cb);
        badge.addView(logo, new android.widget.FrameLayout.LayoutParams(
                dp(28), dp(28), Gravity.CENTER));
        head.addView(badge);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText("CambrianPop");
        t.setTextSize(19f);
        t.setTextColor(Ui.TEXT);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        TextView s = new TextView(this);
        s.setText("弱水时砂 Cambrian · 独立控制面板");
        s.setTextSize(11f);
        s.setTextColor(Ui.MUTED);
        s.setPadding(0, dp(2), 0, 0);
        col.addView(t);
        col.addView(s);
        head.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(head);

        // 状态行（服务 + 连接态 + 权限告警都收在这一行）
        statusChip = new TextView(this);
        statusChip.setTextSize(12f);
        statusChip.setGravity(Gravity.CENTER_VERTICAL);
        statusChip.setPadding(dp(13), dp(10), dp(13), dp(10));
        LinearLayout.LayoutParams scp = new LinearLayout.LayoutParams(-1, -2);
        scp.topMargin = dp(15);
        statusChip.setLayoutParams(scp);
        card.addView(statusChip);

        deviceLabel = new TextView(this);
        deviceLabel.setTextSize(11f);
        deviceLabel.setTextColor(Ui.MUTED);
        deviceLabel.setPadding(dp(3), dp(9), 0, 0);
        card.addView(deviceLabel);
        return card;
    }

    // ---------------- 常用操作 ----------------
    private LinearLayout actionRow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(12);
        rp.setMargins(dp(13), dp(12), dp(13), 0);
        r.setLayoutParams(rp);
        r.addView(bigChip("连接耳机", false, v -> svc("sconn")));
        r.addView(bigChip("弹出弹窗", true, v -> svc("popnow")));
        r.addView(bigChip("读状态", false, v -> svc("iquery")));
        return r;
    }

    // ---------------- 工具与权限 ----------------
    private LinearLayout toolsCard() {
        LinearLayout card = baseCard(18);
        card.addView(Ui.section(this, "工具与权限"));
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        overlayChip = smallChip("悬浮窗权限", false, v -> openOverlay());
        r.addView(overlayChip, chipLp());
        r.addView(smallChip("自启动权限", false, v -> openAutostart()), chipLp());
        r.addView(smallChip("识别耳机", false, v -> svc("detect")), chipLp());
        card.addView(r);
        return card;
    }

    // ---------------- 当前状态 ----------------
    private LinearLayout statusCard() {
        LinearLayout card = baseCard(18);
        card.addView(Ui.section(this, "当前状态"));
        statusBox = new LinearLayout(this);
        statusBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(statusBox);
        return card;
    }

    // ---------------- 变更历史（可折叠） ----------------
    private LinearLayout logCard() {
        LinearLayout card = baseCard(18);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.section(this, "变更历史");
        title.setPadding(0, dp(14), 0, dp(8));
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(title);

        historyTitle = new TextView(this);
        historyTitle.setTextSize(11f);
        historyTitle.setTextColor(Ui.MUTED);
        historyTitle.setPadding(0, 0, dp(8), 0);
        head.addView(historyTitle);

        // 头部只留「日志 开/关」这个总开关；视图折叠放到下面的工具行，两个开关不再挤在一起
        recChip = smallChip("", false, v -> toggleRec());
        LinearLayout.LayoutParams rclp = new LinearLayout.LayoutParams(-2, -2);
        rclp.setMargins(dp(10), 0, 0, 0);
        head.addView(recChip, rclp);
        card.addView(head);

        logHint = new TextView(this);
        logHint.setText("日志已关闭 · 不再记录任何条目，界面也不会滚动刷新");
        logHint.setTextSize(11f);
        logHint.setTextColor(Ui.MUTED);
        logHint.setPadding(0, dp(8), 0, dp(6));
        card.addView(logHint);

        logToolRow = new LinearLayout(this);
        logToolRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = dp(2);
        logToolRow.setLayoutParams(tp);
        logChip = smallChip("", false, v -> toggleLog());
        logToolRow.addView(logChip, chipLp());
        rawChip = smallChip("", false, v -> toggleRaw());
        logToolRow.addView(rawChip, chipLp());
        clearChip = smallChip("清空日志", false, v -> svc("clear"));
        logToolRow.addView(clearChip, chipLp());
        logMiniHint = new TextView(this);
        logMiniHint.setText("仍在记录 · 点展开查看");
        logMiniHint.setTextSize(11f);
        logMiniHint.setTextColor(Ui.MUTED);
        logMiniHint.setGravity(android.view.Gravity.RIGHT | android.view.Gravity.CENTER_VERTICAL);
        logMiniHint.setPadding(dp(8), 0, 0, 0);
        LinearLayout.LayoutParams mhlp = new LinearLayout.LayoutParams(0, -1, 1f);
        logToolRow.addView(logMiniHint, mhlp);
        card.addView(logToolRow);

        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = dp(6);
        historyBox.setLayoutParams(hp);
        card.addView(historyBox);

        paintLogControls();
        return card;
    }

    private void toggleLog() {
        logOpen = !logOpen;
        getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(K_LOG, logOpen).apply();
        paintLogControls();
        h.removeCallbacks(tick);
        h.post(tick);
    }

    /**
     * 日志总开关。关掉之后 PopService.log()/logState() 直接返回：
     * 不再产生条目、不写内存池、不落盘，界面也就不会再滚动输出。
     */
    private void toggleRec() {
        logRec = !logRec;
        PopService.logging = logRec;
        getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(PopService.PREF_LOG, logRec).apply();
        paintLogControls();
        h.removeCallbacks(tick);
        h.post(tick);
    }

    private void toggleRaw() {
        showRaw = !showRaw;
        getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(K_RAW, showRaw).apply();
        paintLogControls();
        h.removeCallbacks(tick);
        h.post(tick);
    }

    private void paintLogControls() {
        if (recChip != null) {
            recChip.setText(logRec ? "日志 开" : "日志 关");
            recChip.setBackground(Ui.round(logRec ? Ui.SURFACE : 0xFFFBE3D6, 12));
            recChip.setTextColor(logRec ? Ui.SUB : Ui.ORANGE);
        }
        boolean rec = logRec;
        if (logChip != null) {
            logChip.setText(logOpen ? "收起" : "展开");
            logChip.setVisibility(rec ? android.view.View.VISIBLE : android.view.View.GONE);
            // 收起时只剩「展开」一个钮，RAW / 清空跟着列表一起隐藏
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) logChip.getLayoutParams();
            lp.weight = logOpen ? 1f : 0f;
            lp.width = logOpen ? 0 : LinearLayout.LayoutParams.WRAP_CONTENT;
            logChip.setLayoutParams(lp);
        }
        if (rawChip != null) {
            rawChip.setText(showRaw ? "RAW 开" : "RAW 关");
            rawChip.setVisibility(logOpen ? android.view.View.VISIBLE : android.view.View.GONE);
        }
        if (clearChip != null) clearChip.setVisibility(logOpen ? android.view.View.VISIBLE : android.view.View.GONE);
        if (logMiniHint != null) logMiniHint.setVisibility(logOpen ? android.view.View.GONE : android.view.View.VISIBLE);
        if (logToolRow != null) logToolRow.setVisibility(rec ? android.view.View.VISIBLE : android.view.View.GONE);
        if (historyBox != null) historyBox.setVisibility(rec && logOpen ? android.view.View.VISIBLE : android.view.View.GONE);
        if (logHint != null) logHint.setVisibility(rec ? android.view.View.GONE : android.view.View.VISIBLE);
    }

    // ---------------- 基础控件 ----------------
    private LinearLayout baseCard(int radius) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.round(Ui.CARD, radius));
        c.setPadding(dp(16), dp(4), dp(16), dp(16));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
        c.setLayoutParams(p);
        return c;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
        p.setMargins(dp(3), dp(4), dp(3), dp(4));
        return p;
    }

    /** 主操作按钮：与弹窗内芯片同一套视觉语言，但更高一点 */
    private TextView bigChip(String text, boolean primary, android.view.View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(14), 0, dp(14));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        if (primary) {
            t.setBackground(Ui.gradient(Ui.PRIMARY, Ui.PRIMARY_D, 15));
            t.setTextColor(0xFFFFFFFF);
        } else {
            t.setBackground(Ui.round(Ui.CARD, 15));
            t.setTextColor(Ui.TEXT);
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
        p.setMargins(dp(3), 0, dp(3), 0);
        t.setLayoutParams(p);
        t.setOnClickListener(l);
        return t;
    }

    private TextView smallChip(String text, boolean primary, android.view.View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(6), dp(11), dp(6), dp(11));
        if (primary) {
            t.setBackground(Ui.gradient(Ui.PRIMARY, Ui.PRIMARY_D, 12));
            t.setTextColor(0xFFFFFFFF);
        } else {
            t.setBackground(Ui.round(Ui.SURFACE, 12));
            t.setTextColor(Ui.SUB);
        }
        t.setOnClickListener(l);
        return t;
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handle(i);
    }

    private void handle(Intent i) {
        if (i == null) return;
        String op = i.getStringExtra("op");
        if (op == null) return;
        PopService s = PopService.instance;
        if (s == null) return;
        i.removeExtra("op");
        switch (op) {
            case "iset": s.injectSet(i.getIntExtra("id", -1), i.getIntExtra("val", -1)); break;
            case "iquery": s.injectQuery(); break;
            case "rose": s.launchRose(); break;
            case "pop": s.showPopup(); break;
            case "hide": s.hidePopup(); break;
            default: break;
        }
    }

    private void openOverlay() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {}
    }

    private void openAutostart() {
        try {
            Intent ai = new Intent();
            ai.setComponent(new ComponentName("com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"));
            ai.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(ai);
        } catch (Exception e) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {}
        }
    }

    private void svc(String op) {
        Intent i = new Intent(this, PopService.class).putExtra("op", op);
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }

    private TextView rowLabel(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(12.5f);
        t.setTextColor(Ui.SUB);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        return t;
    }

    private TextView rowValue(String v, int color) {
        TextView t = new TextView(this);
        t.setText(v);
        t.setTextSize(12.5f);
        t.setTextColor(color);
        t.setGravity(Gravity.END);
        return t;
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            PopService s = PopService.instance;
            boolean alive = s != null;
            boolean link = alive && s.connected();
            boolean ov = android.provider.Settings.canDrawOverlays(MainActivity.this);

            // 顶部状态胶囊：一句话说清"服务在不在、耳机连没连、权限有没有"
            if (!ov) {
                statusChip.setText("○ 悬浮窗权限未开启 · 弹窗无法显示，点下方工具授权");
                setChipBg(statusChip, 0xFFFDEFE4, Ui.ORANGE);
            } else if (!alive) {
                statusChip.setText("○ 后台服务未运行 · 点「连接耳机」拉起");
                setChipBg(statusChip, 0xFFFDEFE4, Ui.ORANGE);
            } else if (link) {
                statusChip.setText("● 耳机已连接 · 弹窗会自动出现");
                setChipBg(statusChip, 0xFFE7F6EF, Ui.GREEN);
            } else {
                statusChip.setText("● 服务运行中 · 等待耳机连接");
                setChipBg(statusChip, Ui.SURFACE, Ui.SUB);
            }

            // 工具区里的悬浮窗芯片同步高亮
            if (overlayChip != null) {
                if (ov) {
                    overlayChip.setBackground(Ui.round(Ui.SURFACE, 12));
                    overlayChip.setTextColor(Ui.SUB);
                    overlayChip.setText("悬浮窗权限");
                } else {
                    overlayChip.setBackground(Ui.round(0xFFFBE3D6, 12));
                    overlayChip.setTextColor(Ui.ORANGE);
                    overlayChip.setText("悬浮窗权限");
                }
            }

            deviceLabel.setText(Spp.isValidMac(Spp.MAC)
                    ? "设备  " + Spp.MAC : "设备  未识别（点「识别耳机」）");

            // 当前状态
            statusBox.removeAllViews();
            boolean first = true;
            for (int id : Decode.PANEL_IDS) {
                String val = "--";
                int color = Ui.MUTED;
                if (id == 0x0D) {
                    if (PopService.firmware != null && PopService.firmware.length() > 0) {
                        val = PopService.firmware; color = Ui.TEXT;
                    }
                } else if (s != null) {
                    Integer v = s.state.get(id);
                    if (v != null) { val = Decode.valLabel(id, v); color = Ui.TEXT; }
                }
                if (!first) statusBox.addView(divider());
                first = false;
                LinearLayout r = new LinearLayout(MainActivity.this);
                r.setOrientation(LinearLayout.HORIZONTAL);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(0, dp(9), 0, dp(9));
                r.addView(rowLabel(Decode.idName(id)));
                r.addView(rowValue(val, color));
                statusBox.addView(r);
            }

            // 变更历史（折叠或关闭时不渲染，省掉每 0.8 秒的重建）
            historyTitle.setText(logRec ? PopService.LOG.size() + " 条" : "已关闭");
            if (logRec && logOpen) {
                historyBox.removeAllViews();
                int shown = 0;
                for (PopService.Entry e : PopService.LOG) {
                    if (e.id == 0x12) continue; // 未处理查询占位，不进历史展示
                    if (shown++ >= 80) break;
                    LinearLayout entry = new LinearLayout(MainActivity.this);
                    entry.setOrientation(LinearLayout.VERTICAL);
                    entry.setPadding(0, dp(7), 0, 0);
                    TextView line = new TextView(MainActivity.this);
                    line.setText(e.time + "  " + e.parse);
                    line.setTextSize(12f);
                    line.setTextColor(Ui.TEXT);
                    entry.addView(line);
                    if (showRaw && e.raw != null && e.raw.length() > 0) {
                        TextView raw = new TextView(MainActivity.this);
                        raw.setText("RAW  " + e.raw);
                        raw.setTextSize(10.5f);
                        raw.setTextColor(Ui.MUTED);
                        raw.setPadding(dp(2), dp(2), 0, 0);
                        entry.addView(raw);
                    }
                    historyBox.addView(entry);
                }
                if (shown == 0) {
                    TextView empty = new TextView(MainActivity.this);
                    empty.setText("暂无记录，连接耳机后自动记录");
                    empty.setTextSize(11.5f);
                    empty.setTextColor(Ui.MUTED);
                    empty.setPadding(0, dp(4), 0, 0);
                    historyBox.addView(empty);
                } else if (shown >= 80) {
                    TextView more = new TextView(MainActivity.this);
                    more.setText("仅显示最近 80 条 · 收起后可省内存与渲染开销");
                    more.setTextSize(10.5f);
                    more.setTextColor(Ui.MUTED);
                    more.setPadding(0, dp(8), 0, 0);
                    historyBox.addView(more);
                }
            }
            h.postDelayed(this, 800);
        }
    };

    private android.view.View divider() {
        android.view.View v = new android.view.View(this);
        v.setBackgroundColor(Ui.LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.6f))));
        return v;
    }

    private void setChipBg(TextView t, int bg, int fg) {
        t.setBackground(Ui.round(bg, 14));
        t.setTextColor(fg);
    }

    @Override protected void onDestroy() { h.removeCallbacks(tick); super.onDestroy(); }
}
