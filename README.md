# AirMic

**PocketKTV** 是一款家庭 K 歌无线麦克风应用。Android 手机通过局域网发送现场人声，Android TV 负责低延迟监听、双人混音和保护。电视上的伴奏仍由原来的音乐或 K 歌应用播放。无需账号、服务器或 Root，不向第三方麦克风输入注入音频。

**0.2 使用一个通用 APK。** 同一安装包支持 Android 手机、平板和 Android TV。没有连接目标电视或真实手机。真实声学延迟、特定播放器的可听混播和长时间稳定性待验证。参见 [实测与限制](docs/RESULTS.md)。

## 在两台设备上安装同一个应用

[查看横屏角色选择页](docs/images/roles.png)

1. 两台设备都安装 `PocketKTV-debug.apk`。首次启动会出现角色选择页，选择角色不会立即录音或播放。
2. 播放声音的设备选 **接收端**，调低音量后按“开启接收”。可使用电视遥控器或手机触屏操作。此角色不请求录音权限。
3. 拾音的设备选 **发送端**，选择接收设备或输入 IPv4 和六位配对码。点击“连接并开启麦克风”后才会请求录音权限。
4. 应用记住上次选择。点击首页“切换角色”可重选。正在运行时需确认“停止并切换”，取消会保持原会话。每台设备同时运行一个角色，切换不会自动开启录音。

0.2 沿用旧版手机包名 com.yexinghe.pocketktv.mobile，签名一致时可覆盖安装。旧版 PocketKTV TV 使用独立包名，升级后仍会保留。请先停止旧版接收服务，避免两个程序争用同一端口。测试播放器只供开发使用。

## 先用电视做三个实验

1. 在电视上选择接收端，调低音量，默认“独占优先”和 2 倍输出缓冲。选“开启接收”，允许通知。无需手机即可运行“测音 30 秒”。打开诊断，记录实际性能、共享模式、帧数、时间戳估计及 XRun。停止接收后能改为强制共享、1 至 4 倍缓冲。
2. 在测音期间选择“后台运行”，再播放第三方伴奏。反过来先播伴奏再开接收，检查是否有暂停、压低或一路无声。电视不争抢音频焦点。独占路径未必能与其他播放器混合，厂商系统也可能限制后台播放。
3. 在手机上选择发送端，连接同一非隔离局域网，选择发现的电视或输入电视 IPv4 和六位配对码。按“连接并开启麦克风”，授权麦克风。看到“传输中”及电视的接收计数增加后再调高音量。用外部同步录音完成[真实延迟测试](docs/TESTING.md)，每次只关闭一个电视音效，记录到[对照表](docs/measurements/television-matrix.csv)。

第二部手机使用同一个当前配对码。电视可独立静音、断开、调整每路增益和混响。手机可在设置中切换输入、自动重连和分帧模式。熄屏前先在前台主动开启，通知里可以静音或彻底停止。**静音仍保持采集，结束使用请按停止。** 接收端的断开按钮会更换配对码。旧地址若已改变请重新选择。

蓝牙备用模式需要在系统设置中先配对。电视停止接收时切换到蓝牙，手机在设置中选择蓝牙备用并允许连接附近设备。两端同样使用六位码。仅支持一路 Classic RFCOMM + Opus，可能延迟更高，尚无实机验证。电视使用蓝牙音箱也会另外增加输出延迟。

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
| 显示等待音频 | 确认手机有录音权限、系统麦克风开关开启且未被其他录音应用占用。检查 UDP 计数 |
| 有包却无声 | 先测电视本地短音，检查实际输出、手机及电视静音、保护状态、系统音量。换共享路径试播 |
| 咔顿、抖动 | 区分接收欠载和设备 XRun。前者先试 5 GHz、电视网线、稳定档，后者适当增加输出缓冲 |
| 延迟偏高 | 优先内置扬声器或有线，关闭杜比、环绕、AI 音效和音画同步补偿，逐项复测。比较低延迟或游戏模式 |
| 啸叫 | 立即静音，降低总增益，移开手机后再手动复位。不要将麦克风放在音箱前方。保护可能误触发或漏检 |

[实施计划](docs/PLAN.md) · [架构](docs/ARCHITECTURE.md) · [通信协议](docs/PROTOCOL.md) · [音频引擎](docs/AUDIO_ENGINE.md) · [测试操作](docs/TESTING.md) · [实际结果与限制](docs/RESULTS.md) · [第三方声明](third_party/README.md) · [维护约定](AGENTS.md)
