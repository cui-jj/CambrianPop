package com.doubao.cambrian;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.TextView;

/** 统一配色、圆角与基础控件样式（纯代码构建，无 XML 依赖） */
public final class Ui {
    private Ui() {}

    public static final int PRIMARY   = 0xFF2F7CF6;
    public static final int PRIMARY_D = 0xFF1E63D6;
    public static final int BG        = 0xFFEEF1F6;
    public static final int CARD       = 0xFFFFFFFF;
    public static final int SURFACE   = 0xFFF2F5FA;
    public static final int TEXT      = 0xFF17202B;
    public static final int SUB       = 0xFF5E6875;
    public static final int MUTED     = 0xFF9AA4B1;
    public static final int LINE      = 0xFFE6EBF2;
    public static final int GREEN      = 0xFF1FA971;
    public static final int ORANGE    = 0xFFE8833A;

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static GradientDrawable round(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusDp);
        return d;
    }

    public static GradientDrawable gradient(int c1, int c2, int radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c1, c2});
        d.setCornerRadius(radiusDp);
        return d;
    }

    /** 分区小标题：浅灰、小号、加粗 */
    public static TextView section(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(12f);
        t.setTextColor(SUB);
        t.setTypeface(null, Typeface.BOLD);
        t.setPadding(0, dp(c, 14), 0, dp(c, 8));
        return t;
    }

    /** 未选中芯片基底 */
    public static TextView chip(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(13f);
        t.setGravity(android.view.Gravity.CENTER);
        t.setPadding(dp(c, 10), dp(c, 12), dp(c, 10), dp(c, 12));
        t.setTextColor(TEXT);
        t.setBackground(round(SURFACE, 14));
        android.widget.LinearLayout.LayoutParams lp =
                new android.widget.LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(dp(c, 4), 0, dp(c, 4), 0);
        t.setLayoutParams(lp);
        return t;
    }

    /** 选中态：主色实心白字；未选中：浅灰底深字 */
    public static void paint(TextView t, boolean selected) {
        if (selected) {
            t.setBackground(gradient(PRIMARY, PRIMARY_D, 14));
            t.setTextColor(0xFFFFFFFF);
        } else {
            t.setBackground(round(SURFACE, 14));
            t.setTextColor(TEXT);
        }
    }
}
