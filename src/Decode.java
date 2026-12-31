package com.doubao.cambrian;

/**
 * 协议字段 ID 与取值的中文对照。
 * 密钥表来自开源项目 OpenRose（RS Common 协议族，对应 Cambrian），
 * 已与本机回读值核对；EQ 档位名称按实机 RoseLink 界面校准。
 *
 *  0x01 触控动作（多字节）
 *  0x07 触控开关        00 开 / 01 关
 *  0x08 入耳检测        00 开 / 01 关
 *  0x09 噪声模式
 *  0x0C 电量
 *  0x0D 固件版本
 *  0x0E 游戏模式
 *  0x12 未处理查询占位（App 不读回包）
 *  0x2A 调音 EQ
 *  0x2B 音频协议 / 多点连接（0=AAC/SBC 多点关；1..3=编码；4=多点连接）
 *  0x2C 降噪档位 1..5
 *  0x2D 通透档位
 *  0x2E 提示音量 1..5
 *  0x33 空间音频（Cambrian 无此能力，查询无响应）
 */
public final class Decode {
    private Decode() {}

    /** 当前状态面板展示顺序 */
    public static final int[] PANEL_IDS = {
            0x09, 0x2D, 0x2A, 0x0E, 0x2B, 0x2C, 0x2E, 0x07, 0x08, 0x0C, 0x0D
    };

    public static String idName(int id) {
        switch (id) {
            case 0x01: return "触控动作";
            case 0x07: return "触控开关";
            case 0x08: return "入耳检测";
            case 0x09: return "噪声模式";
            case 0x0C: return "电量";
            case 0x0D: return "固件版本";
            case 0x0E: return "游戏模式";
            case 0x12: return "未处理查询";
            case 0x2A: return "调音 EQ";
            case 0x2B: return "音频/多点";
            case 0x2C: return "降噪档位";
            case 0x2D: return "通透档位";
            case 0x2E: return "提示音量";
            case 0x33: return "空间音频";
            default: return "未知 0x" + Integer.toHexString(id);
        }
    }

    public static String valLabel(int id, int val) {
        switch (id) {
            case 0x09:
                switch (val) {
                    case 1: return "降噪";
                    case 4: return "风噪";
                    case 2: return "普通";
                    case 3: return "通透";
                }
                break;
            case 0x2D:
                switch (val) {
                    case 5: return "标准通透";
                    case 3: return "人声通透";
                    case 1: return "舒适通透";
                }
                break;
            case 0x2A:
                switch (val) {
                    case 0: return "HIFI";
                    case 1: return "POP";
                    case 2: return "ROCK";
                }
                break;
            case 0x0E: return val == 1 ? "开" : "关";
            case 0x07: return val == 0 ? "开" : "关";
            case 0x08: return val == 0 ? "开" : "关";
            case 0x33: return val == 1 ? "开" : "关";
            case 0x2B:
                switch (val) {
                    case 0: return "AAC/SBC · 多点关";
                    case 4: return "多点连接";
                    case 1: return "编码 1";
                    case 2: return "编码 2";
                    case 3: return "编码 3";
                }
                break;
            case 0x2C: return "档位 " + val;
            case 0x2E: return "音量 " + val;
            case 0x0C: return val + "%";
            case 0x12: return "占位 " + val;
        }
        return String.valueOf(val);
    }
}
