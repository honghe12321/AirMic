# AirMic

**PocketKTV** 是一款家庭 K 歌无线麦克风应用。Android 手机通过局域网发送现场人声，Android TV 负责低延迟监听、双人混音和保护。电视上的伴奏仍由原来的音乐或 K 歌应用播放。无需账号、服务器或 Root，不向第三方麦克风输入注入音频。

**0.3 版** 使用同一个 APK，首次打开选择“当麦克风”或“当音响”。日常操作就在首页，右上角的“调试”用于调整连接和音频参数、测音和查看统计。

[选择角色](docs/images/roles.png) · [横屏选端](docs/images/roles-wide.png) · [手机开麦](docs/images/microphone.png) · [唱歌时的操作](docs/images/singing.png) · [音响横屏首页](docs/images/speaker.png)

## 第一次开唱

1. 手机和电视（或另一台手机）安装 `PocketKTV-debug.apk`，连上同一个 Wi-Fi。电视也可以通过网线接入同一局域网。
2. 播放声音的设备选 **当音响**。调低音量，按 **开启接收**，屏幕上会显示六位配对码。这个角色无需录音权限。
3. 唱歌的手机选 **当麦克风**。发现一台音响时会自动选中，有多台时点选目标。输入配对码，按 **连接并开麦**，允许使用麦克风。手机离音响远一些，再逐步调高音量。
4. 音响上按 **后台运行**，再打开音乐或 K 歌应用播放伴奏。第二部手机可以用相同的配对码加入合唱。
5. 手机上可调整人声音量、音效和轻降噪。音响可控制总音量、全部静音，也可单独调整或断开一支麦克风。**静音时仍在拾音，唱完请按“关闭麦克风”。** 音响按“停止接收”结束会话。

**找不到音响时**，先确认音响已开启接收。手机按“重新查找”，或在音响配对码下按“查看地址”，再到手机点“手动连接”填写地址。主动断开一支麦克风后，音响会更换配对码。

应用记住上次选择。点“切换角色”可重新选择，运行中需确认“停止并切换”。选择角色和重启应用都不会自动开麦。升级沿用原手机包名 `com.yexinghe.pocketktv.mobile`，签名一致时可覆盖安装。旧版独立 PocketKTV TV 请先停止接收，避免占用端口。

## 调试入口

[查看麦克风调试页](docs/images/debug.png)

两个首页右上角都有 **调试**，点“返回首页”或系统返回键可继续当前会话。运行中保留静音和停止操作。切换连接方式或调整音频路径前请先停止对应角色。

| 位置 | 可用功能 |
|---|---|
| 麦克风 → 调试 | 切换蓝牙、选择输入设备、分帧档位、自动重连。开麦后查看输入电平、RTT、包速率和音频流状态 |
| 音响 → 调试 | 设置独占优先或强制共享、输出缓冲、蓝牙备用。开启接收后可测音 30 秒，查看输出路径、每支麦克风的缓冲、抖动、欠载和漂移 |

蓝牙备用需要先在系统设置中配对，两台设备分别进入“调试”切到蓝牙备用，再返回首页连接。只支持一支麦克风，使用 Classic RFCOMM 和 Opus，可能增加延迟。手机与电视之间的蓝牙连接和电视向蓝牙音箱输出是两条独立链路。

## 电视验收

1. 音响在“调试”中开启接收并测音。记录实际共享和性能模式、帧数、时间戳估计及 XRun。停止接收后切换共享模式和 1 至 4 倍输出缓冲对照。
2. 测音期间选择“后台运行”，再播放第三方伴奏。反过来先播伴奏再开接收。检查两路是否同时可听、有无暂停或音量降低。应用不请求音频焦点，独占路径与厂商系统仍可能影响混播。
3. 两台设备连接后，用外部同步录音完成[实际延迟测试](docs/TESTING.md)，每次只关闭一个电视音效，记录到[对照表](docs/measurements/television-matrix.csv)。目前还没有目标电视或真实手机的声学验收数据，详见[实测与限制](docs/RESULTS.md)。

## 工程结构

AirMic 是仓库和 Gradle 工程名，安装后显示为 PocketKTV。构建日常使用的安装包只需执行 `:app:assembleDebug`。手机和电视共用同一入口。

| 目录 | 内容 |
|---|---|
| [app](app) | 产品应用。包含[角色选择](app/src/main/java/com/yexinghe/pocketktv/mobile/ui/RolePicker.kt)、[发送页面](app/src/main/java/com/yexinghe/pocketktv/mobile/ui/sender)和[接收调音台](app/src/main/java/com/yexinghe/pocketktv/mobile/ui/receiver) |
| [engine](engine) | 两个角色共享的会话、发现、传输和 [C++ 实时音频](engine/src/main/cpp) |
| [tests](tests) | 主机音频仿真和独立伴奏测试播放器。应用和引擎各自的单元测试保留在模块内 |
| [tools](tools) | 本地延迟测量与 ADB 诊断采集脚本 |
| [docs](docs) | 设计、协议、验收、测试数据和截图 |
| [third_party](third_party) | Opus 源码归档和许可说明 |

## 构建和安装

- 使用 Gradle Wrapper 8.11.1、AGP 8.9.1、Kotlin 2.0.21、JDK 17 或 21（本次为 Android Studio 的 JBR 21）、Android SDK 35、Build Tools 35、NDK 28.2.13676358 和 CMake 3.22.1。通过 Android Studio SDK Manager 安装，local.properties 中的 sdk.dir 指向本机 SDK。
- 最低 Android 10，目标 API 35。提供 arm64-v8a、armeabi-v7a、x86_64。首次解析依赖需要访问 Google Maven、Maven Central 和 Gradle 分发站，使用时局域网可离线。Xiph 归档已在 third_party，构建时校验。
- 本机 PowerShell 可使用下列命令。其他电脑请替换 JAVA_HOME。macOS/Linux 将 gradlew.bat 改为 ./gradlew。

```powershell
$env:JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"
$env:Path="$env:LOCALAPPDATA\Android\Sdk\platform-tools;$env:Path"
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :engine:testDebugUnitTest
adb devices -l
adb -s PHONE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s TV_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

构建输出位于 `app/build/outputs/apk/debug/app-debug.apk`，交付时命名为 `PocketKTV-debug.apk`。独立测试播放器只在验证后台混播时使用。

需要无线 ADB 时，在电视开发者选项中打开无线调试，按该设备实际显示的地址、配对端口和连接端口操作。仅在可信网络启用，完成后关闭调试。已通过 USB 授权的设备可直接按上面方式安装。

```powershell
adb pair TV_IP:PAIR_PORT
adb connect TV_IP:DEBUG_PORT
adb -s TV_IP:DEBUG_PORT install -r app/build/outputs/apk/debug/app-debug.apk
adb -s TV_IP:DEBUG_PORT shell am start -n com.yexinghe.pocketktv.mobile/.MainActivity
```

电视若不提供无线调试或禁止侧载，请依照设备允许的安装渠道操作。Debug 签名仅供开发测试。

## 诊断与排障

| 现象 | 优先检查 |
|---|---|
| 找不到电视 | 是否开启接收、同一局域网且无访客隔离。直接输入 IPv4，检查 TCP/UDP 38462 |
| 配对失败或反复断开 | 使用屏幕当前配对码，检查是否已占满两路。关闭 VPN 后重试，切换网络后确认电视地址 |
| 已连接但没有人声 | 确认手机有录音权限、系统麦克风开关开启且未被其他录音应用占用。检查 UDP 计数 |
| 有包却无声 | 先测电视本地短音，检查实际输出、手机及电视静音、保护状态、系统音量。换共享路径试播 |
| 咔顿、抖动 | 区分接收欠载和设备 XRun。前者先试 5 GHz、电视网线、稳定档，后者适当增加输出缓冲 |
| 延迟偏高 | 优先内置扬声器或有线，关闭杜比、环绕、AI 音效和音画同步补偿，逐项复测。比较低延迟或游戏模式 |
| 啸叫 | 立即静音，降低总增益，移开手机后再手动复位。不要将麦克风放在音箱前方。保护可能误触发或漏检 |

[实施计划](docs/PLAN.md) · [架构](docs/ARCHITECTURE.md) · [通信协议](docs/PROTOCOL.md) · [音频引擎](docs/AUDIO_ENGINE.md) · [测试操作](docs/TESTING.md) · [实际结果与限制](docs/RESULTS.md) · [第三方声明](third_party/README.md) · [维护约定](AGENTS.md)
