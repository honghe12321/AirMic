# 测试与验收

## 单包角色验证

- 在干净的测试设备上安装同一 APK，首次启动应有两个可点击、可用方向键聚焦的角色。进入任一角色不会自动启动服务。
- 接收端开启时只按需要申请通知和蓝牙权限，未授予麦克风权限时应正常显示配对码。切换至后台再回来保持接收界面。
- 运行中点击“切换角色”，先取消并核对旧会话仍在，再确认。旧端口和音频流释放后应回到选择页，进入发送端无上一角色错误和配对码。
- 重启应用后回到上次选择，检查没有自动采集。发送端主动连接时再申请录音权限。用另一台设备选择接收端，完成配对、传输和反向切换。
- 在电视使用遥控器重复检查，在竖屏手机上检查接收端控制按钮换行和两路混音卡片。
- “当麦克风”与“当音响”首页都只展示日常操作。地址只在手动连接或主动查看时出现。检查两端的“调试”入口，返回后会话、静音、音效和输入内容保持，首页没有 RTT、分帧、输出模式或缓冲参数。
- 用一台、两台、没有在线音响的场景测试自动选择、手选和重新查找。选定的设备离线时不得自动换到另一台。输入配对码时检查键盘遮挡，连接后结束会话，确认配对码已清除。
- 检查亮色、暗色、横屏、较大字体。输入区、配对码和静音按钮应可用。出现啸叫保护提示时应能直接在首页复位。

## 先验证电视

使用 [电视测试表](measurements/television-matrix.csv)。首轮只打开电视端。音量调低，记下电视型号、固件、实际输出、播放器和系统音效基线。保持相同音量、房间位置、路由和负载，每组至少重复三次。没有开关填 N/A，切换后确认选项未被系统联动修改。

1. **Oboe 输出**。默认独占优先、2 倍 burst，开启接收。进入“调试”，按“测音 30 秒”，记录实际共享和性能模式、帧数、采样率、时间戳估计、XRun 增量。停止后逐组更换强制共享和 1、2、3、4 倍缓冲。听有无短音遗漏和爆音。低延迟标志只说明流属性。时间戳估计已经偏大时，先排查电视及输出链路。
2. **伴奏共存**。测音开启后选“后台运行”，切到真实 K 歌软件、音乐或 MV。检查两路是否同时可听、有无暂停、压低、变速和静音。再先放音乐、后开接收和测音。每种顺序都做暂停恢复、切歌、换播放器、返回调音台和切换输出。使用持续人声再重复。记录服务存活、系统轨道状态和实际听感三项。
3. **真实延迟**。关本地测音，接入手机，先用原声并关闭轻降噪，按下面的方法测量。恢复系统基线，每次只关闭杜比、虚拟环绕、AI 音效或音画同步补偿中的一项，再测全部关闭和游戏模式。分别测试内置、模拟有线、ARC、eARC、蓝牙音响。蓝牙音响输出与蓝牙麦克风传输是两个独立变量。

可在授权 ADB 的电脑上每秒抓取一次不含配对码、声音或网络地址的诊断数据。CSV 不覆盖已有文件。工具需要 Python 3.10+ 和 adb。

```powershell
python tools/observe.py tv-baseline.csv -s TV_SERIAL --seconds 60 --label baseline
python tools/observe.py phone-baseline.csv -s PHONE_SERIAL --seconds 60
adb -s TV_SERIAL shell dumpsys audio
adb -s TV_SERIAL shell dumpsys activity service com.yexinghe.pocketktv.mobile
```

CSV 时间单位由列名标示。负的 oboe_us、rtt_us、xruns 表示不可用。重开流或更换会话时分段计算计数器差值。外部 HDMI 设备与电视隐藏 DSP 无法由此工具测全。

## 声学端到端延迟

1. 准备另一台播放扫频的电脑或播放器、一台双通道同步录音机或音频接口、两个麦克风。同一台录音设备负责两个声道，关闭录音端的自动增益、降噪、监听及音画补偿。不要用两个独立手机的时间戳相减。
2. 用小音箱在手机麦克风旁低音量播放生成的十次扫频。左路参考麦克风靠近手机拾音点，右路麦克风贴近电视扬声器但避免过载。隔开直达声和反射，保持手机远离电视。录为 16 位 PCM 双声道 WAV，推荐 48 kHz。录下连接正常与电视端全部静音两份文件。
3. 分析工具在每个声道上匹配相同波形，输出右路峰值减左路峰值的配对时差、中位数和最近秩 P95。默认寻找 8–350 ms 的峰值。总路径差包括声源到手机、电视到右麦，减声源到左麦，单位米。使用 --extra-m 可按约 343 m/s 扣除路径差，保留未修正原始值。
4. 静音对照最好报“没有足够的匹配”，若静音时仍匹配，说明串音或混响足以误导工具。调整位置或隔声后重录，检查左右波形与峰，特别是最短延迟。少于三对会拒绝输出。尽量保留 10 个有效匹配，分组比较。只用一个麦克风可加 --mono 粗测，会把回声误认作回放，不作为验收数据。

```powershell
python tools/latency.py --generate source.wav
python tools/latency.py --analyze recorded.wav
python tools/latency.py --analyze recorded.wav --extra-m 0.1
python tools/latency.py --analyze muted.wav
```

端到端目标为尽量低于 30 ms，报告每组有效样本数、中位数、P95 和异常点。略去静音对照、输入输出不同步、串音或削波时，结果不能用来宣称达标。尽量同时保留音频设置和软件诊断。原始录音只在本地处理。

## 剩余真机检查表

- [ ] 两台手机安装同一 APK，分别选择发送端和接收端，再换成手机与目标 Android TV。验证手动 IPv4、NSD、错误 PIN、过期 PIN、踢出后重配。
- [ ] 两部独立手机同时合唱，对各自执行增益、静音、切换音效、断开和重连，确认另一端持续发声。测试第三路被拒绝。
- [ ] 麦克风启动后锁屏、切应用、通知静音及停止。确认停用后系统麦克风指示消失。撤销权限、杀进程后不自动录音。
- [ ] 切换 Wi-Fi、短断 1/5/30 秒、重新加入、路由器隔离和电视换 IP。测试有线音响拔插、蓝牙输出连接与断开。
- [ ] 从低音量开始验证保护。以合成信号验证增长峰和稳定长音，禁止主动制造大音量啸叫。
- [ ] 先由系统配对两台支持 RFCOMM 的设备，再测试无 Wi-Fi 的 Opus、蓝牙拒权、关蓝牙和重连。
- [ ] 真实连续运行 4 小时，每 15 分钟记录音频指标、内存、温度和电量。比较开头和结束的声学延迟，区分累计计数和增长率。

## 自动化回归

下列命令从仓库根目录运行。Android 构建需要 [README 列出的工具链](../README.md)。主机测试使用本机 C++17 编译器、CMake 3.22 或更高版本和 Python 3.10 或更高版本。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :engine:testDebugUnitTest :app:lintDebug :engine:lintDebug
python tools/test_latency.py
cmake -S tests/native -B build/native-tests -DCMAKE_BUILD_TYPE=Release
cmake --build build/native-tests --config Release
ctest --test-dir build/native-tests -C Release --output-on-failure
```

应用单元测试覆盖首次选择、活动会话优先级、最近地址、发现设备选择、地址检查和错误提示。引擎单元测试覆盖角色状态、握手、分帧、认证、重放与异常输入。主机 CTest 在 Release 下也启用断言，执行基础音频测试、四小时加速漂移模拟和含丢包、重复、乱序及断网的仿真。运行 `ctest --test-dir build/native-tests -C Release -V` 可查看队列和漂移统计。仿真时长不能当作硬件运行时间。

若无需 CMake，可用下面的方式直接编译并传入自定义参数。Windows 使用支持 C++17 的 g++，其他系统可调整输出程序名称。

```powershell
New-Item -ItemType Directory -Force -Path build | Out-Null
g++ -std=c++17 -O2 -pthread -Iengine/src/main/cpp tests/native/audio_test.cpp -o build/audio-test.exe
.\build\audio-test.exe
.\build\audio-test.exe 14400 150 0 0 6000 0 0
.\build\audio-test.exe 120 100 100 4000 6000 50 320000
```

C++ 自定义参数依次为模拟秒数、发送时钟 ppm、万分之几的丢包、均匀随机抖动半幅 µs、固定延迟 µs、万分之几的重复、从第 10 秒起断网的 µs。抖动幅度大于半帧会自然产生乱序。默认跑环形队列并发、分帧、重排、回绕、异常输入、滤波、限幅、混响、双声部、啸叫和漂移测试。

Android 集成测试在专用设备上运行，先停止电视接收服务以释放端口。测试不打开麦克风，会向默认输出发送两路小音量合成音。只连接目标测试设备，再运行以下命令。

```powershell
.\gradlew.bat :engine:connectedDebugAndroidTest
.\gradlew.bat :tests:player:assembleDebug
adb -s TV_SERIAL install -r tests/player/build/outputs/apk/debug/player-debug.apk
adb -s TV_SERIAL shell am start -n com.yexinghe.focusprobe/.Probe
```

独立测试播放器为调试工具，没有桌面入口，取得 GAIN 焦点后播放 60 秒，返回键停止。仅用于复现焦点竞争。真实软件可能采取完全不同的策略。具体已执行结果见 [RESULTS.md](RESULTS.md)。
