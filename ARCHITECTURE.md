# PocketKTV 架构

## 运行单元

| 模块 | 责任 |
|---|---|
| app | 唯一应用入口。首次选择角色，保存本机偏好，运行中切换需确认停止。发送界面使用 Compose / Material 3。发现、连接、录音授权、输入选择、采集电平历史、增益、预设、调试。沿用原工程模块名 |
| app-tv | 接收界面 Android 库，随 app 打包。支持 Compose for TV 和手机触控调音、配对、路由诊断、主动断开、后台和本地测音 |
| engine | 两端共享的服务、协议、传输、认证、JNI 和 C++17 信号处理 |
| tests/player | 只为测试而构建的独立包。获得媒体焦点后播放 330 Hz 缓变音，60 秒自动结束 |

手机和电视安装同一 APK，各自选择角色。包名沿用 com.yexinghe.pocketktv.mobile，同时注册普通和 Leanback 桌面入口。单台设备一次只运行一个角色，运行中的 AudioService 决定显示哪个界面，等待会话完全关闭后才开放角色选择。两边都不依赖云或账号。没有录音文件、系统混音采集或虚拟麦克风。通信代码在 engine/src/main/java/com/yexinghe/pocketktv，音频代码在 engine/src/main/cpp。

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
