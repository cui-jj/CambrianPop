package com.doubao.cambrian;

/** 弹窗 App 与 hook 模块共用的常量与工具，不依赖任何 Xposed 类 */
public class Bridge {
    public static final String TARGET = "cn.ikaile.ruoshui.client";
    public static final String ACT_RX = "com.doubao.cambrian.RX";
    public static final int PORT = 47631;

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