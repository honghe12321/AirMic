# PocketKTV 架构

## 运行单元

| 模块 | 责任 |
|---|---|
| [app](../app) | 唯一产品应用。普通桌面与电视入口共用 MainActivity。角色选择、权限、发送端、接收端、遥控器与触屏交互。 |
| [engine](../engine) | Android 库。管理前台服务、会话状态、传输、认证、JNI 和 C++17 实时音频。 |
| [tests/player](../tests/player) | 测试用独立应用。获得媒体焦点后播放 330 Hz 缓变音，60 秒自动结束。 |

手机和电视安装同一个 APK，包名保持 `com.yexinghe.pocketktv.mobile`。应用同时注册普通和 Leanback 桌面入口。单台设备同一时间只运行一个角色。没有云端账号、录音文件、系统混音采集或虚拟麦克风。

## 代码入口

- [MainActivity](../app/src/main/java/com/yexinghe/pocketktv/mobile/MainActivity.kt) 托管 Compose。[PocketKtvApp](../app/src/main/java/com/yexinghe/pocketktv/mobile/ui/PocketKtvApp.kt) 处理角色选择、重启恢复和切换确认。活动会话优先于本机偏好，正在停止时保留原控制界面，等待音频流和端口释放。
- [发送端](../app/src/main/java/com/yexinghe/pocketktv/mobile/ui/sender) 负责配对、输入选择和电平显示。[接收端](../app/src/main/java/com/yexinghe/pocketktv/mobile/ui/receiver) 负责双路混音控制、测音和诊断。宽屏采用双栏布局，电视模式使用深色界面、默认焦点和遥控器控件。手机也能作为接收端。
- [AudioCommands](../engine/src/main/java/com/yexinghe/pocketktv/AudioCommands.kt) 在应用内部封装控制命令。启动时必须给出 `AudioRole`，缺失或无效的角色和分帧档位会被拒绝。网络协议仍按原有格式编码，见[通信协议](PROTOCOL.md)。
- [AudioService](../engine/src/main/java/com/yexinghe/pocketktv/AudioService.kt) 管理前台服务生命周期。[传输层](../engine/src/main/java/com/yexinghe/pocketktv/Transport.kt) 处理 Wi-Fi 和蓝牙会话。[原生引擎](../engine/src/main/cpp) 执行采集、播放、缓冲和混音，详见[音频引擎](AUDIO_ENGINE.md)。
- [主机测试](../tests/native) 直接包含生产引擎头文件。[测量工具](../tools) 在电脑上分析延迟或采集匿名指标，详见[验证步骤](TESTING.md)。

两个角色共用[页面布局](../app/src/main/java/com/yexinghe/pocketktv/mobile/ui/Stage.kt)和[会话控件](../app/src/main/java/com/yexinghe/pocketktv/mobile/ui/SessionControls.kt)。调试页只改变显示内容，保持原会话。技术统计、流参数和底层错误留在调试页，普通界面保留连接、静音、音效、音量及保护提示。发送端配对码只保存在当前界面内存中。

## 生命周期

1. 前台 Activity 按当前角色请求实际用到的权限，用户点击启动。AudioService 立即建立通知，持有可续期的 CPU 唤醒锁，返回 START_NOT_STICKY。手机仅在握手成功后开启输入流。切换应用不会主动停止服务。
2. 电视启动输出，建立 TCP 和 UDP 监听，生成本次接收的六位码，尝试注册局域网服务。手机选择发现结果或手动输入 IPv4。旧手机可通过最近四个地址重新选择。私有 SharedPreferences 保存本机角色、地址和上次成功的分帧模式，不保存口令或会话密钥。
3. 局域网采用独立 TCP 控制和 UDP 音频。TransportSession 按槽维护两个已认证发送端。蓝牙会话单独选择，使用系统已配对设备、RFCOMM 和 Opus，当前只接一路。
4. 手机状态从 CONNECTING、PAIRING、READY 进入 STREAMING，最后一步需要接收端报告新包。中断进入 RETRY，退避为 0.5、1、2、4、8 秒，未成功过的网络连接限制重试次数。电视通过 LISTENING、READY、STREAMING 区分已打开输出、已配对和实际来包。错误单独显示。
5. 用户停止后取消协程、关闭录音流及套接字，解除阻塞的读操作。回收监听、路由回调、唤醒锁和前台通知。用户主动踢出一路时更新配对码，已有另一条已认证连接保持。电视 IP 改变后需重新选择地址。服务不自行恢复被系统杀死的录音。

## 线程和所有权

- Activity 通过 Intent 控制本应用未导出的服务。界面按生命周期观察只读 StateFlow。设备统计每 200 ms 汇总一次，包速率约每秒更新一次。电平历史是分时段峰值包络，不展示虚构的采样波形。
- 服务的 IO 协程负责握手、心跳、重连和监控。UDP 的发包或收包运行于独立单线程调度器。Java 加解密、Socket、JNI、FFT 都在回调外。低优先级工作与 Oboe 的音频时钟分离。
- Engine 的同步边界只保护非实时工作线程使用的原生句柄。服务打开和关闭流，Oboe 持有共享回调对象。回调只操作预分配缓冲、滤波状态和无锁原子量，不等待 JNI 锁。新一代会话的 ID 会使队列中旧帧无效。
- 电视不请求音频焦点。输出按媒体用途打开，让系统决定是否混合。独占、低延迟标签与时间戳均取自实际打开的流。默认音频路由变化、错误或回调停滞触发服务线程重开，音频可能短暂中断。不能控制电视系统级后处理、直通模式或其他应用的策略。

## 实现取舍

为确保可以复用当前 SDK，保留 AGP 8.9.1 与 API 35。使用服务拥有的状态流和 Compose 可保存状态，未再引入一层 ViewModel 或 DataStore。没有云、分析 SDK、隐藏接口、主动蓝牙扫描、定位、磁盘录音或超出当前使用需求的权限。首次配对依赖物理可见的电视码，避免在公共屏幕长时间展示。

相关平台依据包括 [AGP 兼容范围](https://developer.android.com/build/releases/agp-8-9-0-release-notes)、[前台服务类型](https://developer.android.com/develop/background-work/services/fgs/service-types)、[媒体焦点](https://developer.android.com/media/optimize/audio-focus)、[NSD](https://developer.android.com/develop/connectivity/wifi/use-nsd)、[局域网权限](https://developer.android.com/privacy-and-security/local-network-permission) 和 [蓝牙权限](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions)。升级目标 SDK 时重新评估局域网授权与服务限制。
