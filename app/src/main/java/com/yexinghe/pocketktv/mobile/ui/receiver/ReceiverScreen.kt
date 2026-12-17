package com.yexinghe.pocketktv.mobile.ui.receiver

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yexinghe.pocketktv.*
import com.yexinghe.pocketktv.mobile.ui.*

@Composable
internal fun ReceiverScreen(switchRole: () -> Unit, background: () -> Unit) {
    val ctx = LocalContext.current
    val session by AudioService.ui.collectAsStateWithLifecycle()
    val state = session.forRole(AudioRole.RECEIVER)
    var debug by rememberSaveable { mutableStateOf(false) }
    var bluetooth by rememberSaveable { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var shared by rememberSaveable { mutableStateOf(false) }
    var bursts by rememberSaveable { mutableIntStateOf(2) }
    fun start() {
        denied = bluetooth && !ctx.canUseBluetooth()
        if (!denied) ctx.startAudio(Config(
            role = AudioRole.RECEIVER, shared = shared, bursts = bursts, bluetooth = bluetooth
        ))
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { start() }
    fun open() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        if (bluetooth && Build.VERSION.SDK_INT >= 31 && !ctx.canUseBluetooth())
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        if (permissions.isEmpty()) start() else request.launch(permissions.toTypedArray())
    }

    BackHandler { if (debug) debug = false else background() }
    Stage(debug, switchRole, toggleDebug = { debug = !debug }) {
        if (state.protected) {
            Panel {
                Problem("检测到啸叫，已自动静音。请调低音量，让手机远离音响。")
                Action("已调低音量，恢复播放") { ctx.resetProtection() }
            }
        }
        if (debug) {
            if (state.running) LiveActions(state)
            SplitStage(first = {
                Panel {
                    Heading("音响设置")
                    if (state.running) {
                        Hint("停止接收后可调整连接、播放模式和缓冲。")
                        Text(if (bluetooth) "蓝牙 · RFCOMM · Opus" else "Wi-Fi · UDP · PCM")
                        Text((if (shared) "强制共享" else "独占优先") + "  ·  输出缓冲 × $bursts")
                        Action(if (state.tone > 0) "停止测音  ${state.tone}s" else "测音 30 秒",
                            Modifier.fillMaxWidth(), Style.Primary) { ctx.tone(if (state.tone > 0) 0 else 30) }
                        Action("后台运行", Modifier.fillMaxWidth(), onClick = background)
                    } else {
                        Action(if (bluetooth) "蓝牙备用 · 切换 Wi-Fi" else "Wi-Fi · 切换蓝牙备用",
                            Modifier.fillMaxWidth()) { bluetooth = !bluetooth; denied = false }
                        Action(if (shared) "强制共享" else "独占优先", Modifier.fillMaxWidth()) { shared = !shared }
                        Action("输出缓冲 × $bursts", Modifier.fillMaxWidth()) { bursts = bursts % 4 + 1 }
                        Hint("缓冲按设备的 framesPerBurst 计算。伴奏和人声无法同时播放时，可尝试强制共享。")
                        Action("开启接收", Modifier.fillMaxWidth(), Style.Primary, onClick = ::open)
                    }
                    if (bluetooth) Hint("蓝牙仅支持一支麦克风，延迟可能较高。")
                    if (denied) Problem("请允许连接附近设备。")
                }
            }, second = { DebugStats(state) })
        } else if (!state.running) {
            SplitStage(first = {
                RoleBanner(AudioRole.RECEIVER, "我的音响", "让这台设备放出你的歌声。", wideScreen)
                if (denied) Problem("请允许连接附近设备。")
                Problem(state.userMessage(bluetooth))
                Action("开启接收", Modifier.fillMaxWidth().firstControl(), Style.Primary, onClick = ::open)
                Hint("开始前请调低音响音量，避免啸叫。")
            }, second = {
                Panel {
                    Heading("怎么连接？")
                    Step(1, if (bluetooth) "在系统蓝牙设置里先配对这两台设备。" else "将手机和音响连上同一个 Wi-Fi。")
                    Step(2, "在这里开启接收，屏幕上会出现配对码。")
                    Step(3, "在手机上选“当麦克风”，输入配对码，就能开唱。")
                }
            })
        } else {
            Listening(state, bluetooth, background)
        }
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(vertical = 5.dp)) {
        Box(Modifier.size(32.dp).background(seafoam, CircleShape), contentAlignment = Alignment.Center) {
            Text(number.toString(), color = roleInk, fontWeight = FontWeight.Bold)
        }
        Text(text, fontSize = if (wideScreen) 18.sp else 16.sp, lineHeight = 25.sp)
    }
}

@Composable
private fun Listening(state: SessionState, bluetooth: Boolean, background: () -> Unit) {
    val ctx = LocalContext.current
    val tracks = state.tracks.take(if (bluetooth) 1 else 2)
    val count = tracks.count { it != null }
    var reveal by rememberSaveable { mutableStateOf(false) }
    SplitStage(first = {
        Column(Modifier.fillMaxWidth().background(seafoam, RoundedCornerShape(26.dp)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val title = when {
                state.phase == Phase.STOPPING -> "正在停止"
                count > 0 -> "已连接 $count 支麦克风"
                state.pin.isBlank() -> "正在开启音响…"
                else -> "等待麦克风连接"
            }
            Text(title, color = roleInk, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            if (state.pin.isNotBlank() && count < tracks.size) {
                Text(if (count == 0) "在手机上输入配对码" else "再连接一支麦克风", color = roleInk)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Keep all six digits on one line, including at large system font sizes.
                    val size = (maxWidth.value / 4.8f).coerceAtMost(72f) / LocalDensity.current.fontScale.coerceAtLeast(1f)
                    Text(state.pin, color = roleInk, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                        fontSize = size.sp, letterSpacing = (size * .11f).sp, lineHeight = (size * 1.22f).sp)
                }
                if (!bluetooth) {
                    Action(if (reveal) "收起地址" else "查看地址", style = Style.Ink) { reveal = !reveal }
                    if (reveal) Text(state.host.ifBlank { "正在获取地址…" }, color = roleInk, fontSize = 18.sp)
                }
            }
        }
        Problem(state.userMessage(bluetooth))
        if (state.mix.mute) Problem("人声已全部静音。")
        if (state.tone > 0) Action("停止测音") { ctx.tone(0) }
        LiveActions(state)
        Action("后台运行", Modifier.fillMaxWidth().firstControl(), Style.Primary, onClick = background)
        Hint("在后台继续播放人声，切到音乐应用就能放伴奏。")
    }, second = {
        if (count == 0) {
            Panel {
                Heading("用手机加入")
                Step(1, "打开手机上的 PocketKTV，选择“当麦克风”。")
                Step(2, if (bluetooth) "在调试里选择蓝牙备用，再选这台设备。" else "选择这台音响，确认手机和音响在同一个网络。")
                Step(3, "输入这里的配对码，点“连接并开麦”。")
            }
        } else {
            VoiceVolume("总音量", state.mix)
            tracks.forEachIndexed { index, track ->
                if (track != null) key(track.id) { MixerChannel(index, track) }
            }
        }
    })
}
