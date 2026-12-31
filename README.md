# CambrianPop

一个独立的 Android 控制面板，为 **ROSESELSA CAMBRIAN（弱水时砂 寒武纪）头戴降噪耳机** 提供 MIUI 风格的连接弹窗与常驻控制通知。

> 非官方项目，与弱水时砂 / ROSESELSA 无任何关联。本项目不包含 RoseLink 的任何代码或资源。

## 它解决什么问题

本项目只做最常用的几件事：

- 蓝牙连上耳机即自动弹出控制弹窗，无需打开任何 App
- 弹窗内直接切换：噪声模式、通透档位、调音 EQ、游戏模式
- 关掉弹窗后从状态栏常驻通知随时再次唤起
- **完全独立运行**，不依赖 RoseLink，也不需要 root 或 LSPosed

## 功能

| 功能 | 协议 ID | 说明 |
| --- | --- | --- |
| 噪声模式 | `0x09` | 降噪 / 风噪 / 普通 / 通透 |
| 通透档位 | `0x2D` | 标准通透 / 人声通透 / 舒适通透 |
| 调音 EQ | `0x2A` | HIFI / POP / ROCK |
| 游戏模式 | `0x0E` | 开 / 关（低延迟） |
| 降噪档位 | `0x2C` | 1–5，面板只读 |
| 提示音量 | `0x2E` | 1–5，面板只读 |
| 多点连接 | `0x2B` | 面板只读 |
| 触控开关 / 入耳检测 | `0x07` / `0x08` | 面板只读 |
| 电量 / 固件版本 | `0x0C` / `0x0D` | 状态展示 |

除弹窗之外，主界面还提供：一键重连 / 读状态 / 弹出弹窗、悬浮窗与自启动权限快捷入口、耳机地址自动识别（含「识别耳机」兜底探测）、当前状态面板，以及可整卡收起的变更历史（支持 RAW 十六进制对照）。

## 截图

**弹窗与状态栏**

| 弹窗 · 已连接 | 弹窗 · 未连接 | 状态栏通知 |
| --- | --- | --- |
| ![popup](docs/v16_popup.jpg) | ![popup-offline](docs/v110_popup.jpg) | ![notif](docs/v16_notif.jpg) |

**主界面**

| 日志展开（默认） | 日志收起 | 日志关闭 |
| --- | --- | --- |
| ![main](docs/v23_main.jpg) | ![main-collapsed](docs/v23_collapsed.jpg) | ![main-logoff](docs/v23_logoff.jpg) |

- **已连接**：状态胶囊变绿并显示实时电量，芯片可点，通透模式行只在选中「通透」时出现
- **未连接**：胶囊变橙提示「点此重连」，操作芯片整体置灰禁用，避免向死通道下发指令
- **状态栏**：常驻通知，已连接时直接循环切换降噪、未连接时只留「重连 / 面板」
- **主界面**：概览卡（状态胶囊 + 设备地址）、常用操作、工具与权限、当前状态、变更历史
- **日志开关**：变更历史卡片有两级控制，位置分开——「日志 开 / 关」在卡片头部右上角，是总开关，关掉后 `log()` / `logState()` 直接返回，不再产生条目、不写内存池、不落盘，界面也不再滚动刷新；「收起 / 展开」下沉到下方工具行，与「RAW 开 / 关」「清空日志」三等分。收起后工具行只留一个「展开」钮，右侧灰字提示「仍在记录 · 点展开查看」，随时可点回来。两个状态都会记住

## 工作原理

耳机使用 **杰理（JieLi）方案**，通过经典蓝牙 RFCOMM 与 App 通信：

- 私有控制通道位于 **RFCOMM channel 6**（非标准 SPP UUID，需反射 `createRfcommSocket(6)`）
- 另有 `ch5` 为杰理加密通道，本项目不涉及
- 帧格式为 `FF 00 <len> <payload> AA`（下行）/ `DD 00 <len> <payload> AA`（上行），无校验和

协议字段定义参考了开源项目 [OpenRose](https://github.com/DOHEX/OpenRose)（RS Common 协议族，GPL-3.0），并逐项与本机实测回读核对。本项目代码为独立实现，未复制其源码。

## 设备识别

**不需要手动填写蓝牙地址**，也不需要改代码。识别分三层，从快到稳：

1. **本地记忆**：连接成功过的地址会写入 `SharedPreferences`（键 `device_mac`），下次直接复用，换耳机/换手机时删掉 App 数据即可重置。
2. **名称匹配**：扫系统已配对设备列表，名称含 `CAMBRIAN` / `ROSESELSA` / `弱水` 的直接认定为耳机。正常情况走这一层，毫秒级完成。
3. **通道探测**：前两层都没结果时（比如耳机被改成了别的蓝牙名），逐个已配对设备尝试打开私有通道 `ch6`，能建立连接的即为耳机。每个设备限时 4 秒，探测完立刻关闭 socket，不占用正式控制通道。

第 3 层也可以手动触发：主界面 **「识别耳机」** 按钮，或 `am start-foreground-service -n com.doubao.cambrian/.PopService --es op detect`。

主界面状态面板下方会显示当前识别到的 `设备 <MAC>`；未识别时提示点「识别耳机」。

> 设计取舍：OpenRose 的做法是把已配对设备列表丢给用户手选。本项目的目标是"连上就弹窗"的全自动体验，所以默认自动判定，同时保留名称匹配失败时的兜底探测，不打扰用户。

## 构建

不依赖 Gradle，直接用 SDK 自带工具链：`aapt2 → javac → d8 → zipalign → apksigner`，一次构建约 5 秒。

**准备工具链**（放在仓库的 `tools\`、上一级的 `tools\` 或再上一级的 `tools\`，脚本会自动找）：

```
tools/
├── jdk/jdk-17.0.2/                     # 任意 JDK 17
├── sdk/build-tools/33.0.2/             # 版本号可换，脚本取最高的
├── sdk/platforms/android-33/android.jar
└── debug.keystore                      # 首次构建自动生成
```

**构建**：

```powershell
.\build.ps1          # 自动找工具链，输出 CambrianPop.apk
```

**常用参数**：

| 参数 | 作用 |
| --- | --- |
| `-Install` | 构建后直接 `adb install -r` 到已连接手机，并顺手把悬浮窗权限设回 `allow`（MIUI 覆盖安装会重置它） |
| `-Adb "路径"` | 手动指定 adb（默认从 `ANDROID_HOME` / PATH 找） |
| `-Version 1.11 -Build 12` | 改版本名与 versionCode |
| `-Tools "D:\android\tools"` | 工具链在别处时手动指定 |
| `-Clean` | 只清理 `build\` 和旧产物 |

```powershell
.\build.ps1 -Install                      # 改完代码一条命令装机
.\build.ps1 -Version 1.11 -Build 12       # 出正式包
```

**目录结构**（源码平铺，不套包名层级目录）：

```
CambrianPop/
├── build.ps1            # 构建脚本
├── AndroidManifest.xml
├── src/                 # 12 个 .java，直接平铺
├── xstub/               # LSPosed API 编译桩，仅编译用，不进 dex
├── res/                 # 图标资源（密度目录是 Android 规范要求）
├── assets/              # xposed_init / xposed_scope
└── docs/                # README 截图
```

Java 的源码目录不必和 package 对应：脚本把 `.java` 文件清单显式传给 `javac`，所以 `src/` 下不再有 `com/doubao/cambrian/` 三层空目录。如果你用 Android Studio / IDEA 打开，需要把 `src` 添加为 Sources Root。

## 使用

1. 安装 APK，首次运行授予三项权限：
   - **在其他应用上层显示**（悬浮窗）—— 弹窗必需，被收回会导致弹窗静默消失
   - **自启动** —— 后台保活必需（MIUI 路径：安全中心 → 权限管理 → 自启动）
   - 电池优化设为「无限制」
2. 正常配对并连接耳机，弹窗会自动出现。若主界面显示「设备 未识别」，点一次「识别耳机」。
3. 若权限被系统收回，常驻通知与主界面都会标红提示，点按直达授权页。

## 兼容性

- 开发与实测环境：Redmi K40S，Android 12（MIUI 13）
- `minSdk 26` / `targetSdk 28`
- 理论上适用于所有使用同类杰理方案 + 相同 RS Common 协议的弱水时砂型号，但**仅在本机型号上验证过**，其他型号请自行测试

## 已知限制

- 频道偶发半包回读，个别字段会短时显示 `--`，下一次心跳或手动「读状态」自愈
- MIUI 中「强行停止」应用后，广播与闹钟都无法再唤起进程，需手动点一次图标（Android 平台限制）
- 每次 `adb install -r` 覆盖安装后，悬浮窗权限会被 MIUI 重置（用 `.\build.ps1 -Install` 安装会自动设回）

## Xposed 模块（可选）

仓库内含一份可选的 LSPosed 模块代码（`HookEntry.java` / `Xp.java`），原本用于旁路监听 RoseLink 已建立的通道。**主线功能完全不依赖它**，普通用户无需安装 LSPosed。保留代码仅供研究参考。

## 许可证

代码以 **GPL-3.0** 发布，与所参考的 OpenRose 项目保持一致。

## 致谢

- **[豆包](https://www.doubao.com/)** —— 本项目自协议逆向、界面设计、逐轮实机联调到代码通用化与仓库整理，全程由豆包提供大力支持
- [OpenRose](https://github.com/DOHEX/OpenRose) —— RS Common 协议字段与帧结构的公开研究
