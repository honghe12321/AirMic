package com.yexinghe.pocketktv.mobile.ui.sender

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yexinghe.pocketktv.*
import com.yexinghe.pocketktv.mobile.DevicePreferences
import com.yexinghe.pocketktv.mobile.ui.*

@Composable
internal fun SenderScreen(preferences: DevicePreferences, switchRole: () -> Unit) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val session by AudioService.ui.collectAsStateWithLifecycle()
    val state = session.forRole(AudioRole.SENDER)
    val running = state.running
    var history by remember { mutableStateOf(preferences.recentHosts) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf("") }
    var scan by remember { mutableIntStateOf(0) }
    var ip by rememberSaveable { mutableStateOf(history.firstOrNull().orEmpty()) }
    var code by remember { mutableStateOf("") }
    var profile by rememberSaveable { mutableStateOf(preferences.profile) }
    var bluetooth by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var paired by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    var retry by rememberSaveable { mutableStateOf(true) }
    var device by rememberSaveable { mutableIntStateOf(0) }
    var debug by rememberSaveable { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyMap<String, String>()) }
    val target = networkTarget(manual, ip, picked, found.values)

    fun refreshBluetooth() {
        paired = ctx.pairedDevices()
        if (paired.none { it.second == address }) address = paired.firstOrNull()?.second.orEmpty()
    }
    val btPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) refreshBluetooth()
    }
    LaunchedEffect(bluetooth) { if (bluetooth) refreshBluetooth() }
    DisposableEffect(running, bluetooth, scan) {
        val browse = if (!running && !bluetooth) Discovery(ctx) { found = it }.also { it.start() } else null
        onDispose { browse?.close() }
    }
    LaunchedEffect(state.phase) {
        if (running) found = emptyMap()
        if (state.phase == Phase.STREAMING) {
            code = ""
            if (!bluetooth) history = preferences.rememberConnection(state.host, profile)
        }
    }
    fun begin() {
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            warning = "请允许使用麦克风后重试。"
            return
        }
        if (code.length != 6 || (if (bluetooth) address.isBlank() else !validAddress(target))) {
            warning = "请重新选择音响，再输入配对码。"
            return
        }
        warning = ""
        ctx.startAudio(Config(
            role = AudioRole.SENDER,
            ip = if (bluetooth) address else target,
            code = code,
            profile = if (bluetooth) Profile.STABLE else profile,
            device = device,
            retry = retry,
            bluetooth = bluetooth
        ))
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { begin() }
    BackHandler(debug) { debug = false }
    fun chooseBluetooth() {
        if (Build.VERSION.SDK_INT >= 31 && !ctx.canUseBluetooth())
            btPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
        else refreshBluetooth()
    }
    fun connect() {
        focus.clearFocus()
        val required = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) required.add(Manifest.permission.POST_NOTIFICATIONS)
        if (required.all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) begin()
        else permission.launch(required.toTypedArray())
    }
    Stage(debug, switchRole, toggleDebug = { focus.clearFocus(); debug = !debug }) {
        if (debug) {
            if (running) LiveActions(state)
            SplitStage(first = {
                Panel {
                    Heading("麦克风设置")
                    if (running) Hint("关闭麦克风后可以更改连接和输入设置。")
                    Action(if (bluetooth) "蓝牙备用 · 切换 Wi-Fi" else "Wi-Fi · 切换蓝牙备用",
                        enabled = !running) {
                        bluetooth = !bluetooth
                        code = ""
                        warning = ""
                        if (bluetooth) chooseBluetooth()
                    }
                    if (bluetooth) {
                        Hint("RFCOMM · Opus 10 ms · 延迟可能较高，请先完成系统配对。")
                    } else {
                        Hint("局域网 UDP · 48 kHz / 16 bit / 单声道")
                        Profile.entries.forEach { mode ->
                            Action(mode.label, Modifier.fillMaxWidth(),
                                if (mode == profile) Style.Primary else Style.Soft, enabled = !running) { profile = mode }
                        }
                    }
                    val choices = remember {
                        val inputs = ctx.getSystemService(AudioManager::class.java)
                            .getDevices(AudioManager.GET_DEVICES_INPUTS)
                        listOf(0 to "跟随系统") + inputs.map { it.id to it.description() }
                    }
                    val current = choices.indexOfFirst { it.first == device }
                    Action("输入 · " + (choices.getOrNull(current)?.second ?: "设备已断开"), enabled = !running) {
                        device = choices[(current + 1) % choices.size].first
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("中断后自动重连", Modifier.weight(1f))
                        Switch(checked = retry, onCheckedChange = { retry = it }, enabled = !running)
                    }
                }
            }, second = {
                DebugStats(state)
                if (running) Panel { InputMeter(state, detail = true) }
            })
        } else if (!running) {
            SplitStage(first = {
                RoleBanner(AudioRole.SENDER, "无线麦克风", "连上音响，就能开唱。", wideScreen)
                Problem(warning.ifBlank { state.userMessage(bluetooth).orEmpty() })
                Panel {
                    if (bluetooth) {
                        Heading("蓝牙音响")
                        Hint("请选择已经配对的设备。蓝牙可能有延迟。")
                        paired.forEach { (name, mac) ->
                            Action(name, Modifier.fillMaxWidth(), if (address == mac) Style.Primary else Style.Soft) {
                                if (address != mac) code = ""
                                address = mac
                            }
                        }
                        Action("刷新设备", onClick = ::chooseBluetooth)
                    } else {
                        NetworkChoice(found, target, {
                            if (it != target) code = ""
                            picked = it
                        }, manual, {
                            code = ""
                            manual = !manual
                            if (!manual) picked = ""
                        }, ip, {
                            if (it != ip) code = ""
                            ip = it
                        }, history) {
                            code = ""
                            found = emptyMap()
                            picked = ""
                            scan++
                        }
                    }
                }
            }, second = {
                PairingForm(code, {
                    if (!manual && !bluetooth && target.isNotBlank()) picked = target
                    code = it
                }, if (bluetooth) address.isNotBlank() else validAddress(target), ::connect)
                Hint("开麦前请调低音响音量，手机离音响远一些。")
            })
        } else {
            val mix = state.mix
            SplitStage(first = {
                val title = when (state.phase) {
                    Phase.STREAMING -> if (mix.mute) "已静音" else "开麦中"
                    Phase.STOPPING -> "正在关闭"
                    Phase.RETRY -> "正在重连"
                    Phase.PAIRING -> "正在配对"
                    Phase.READY -> "已连接"
                    else -> "正在连接"
                }
                val message = when {
                    mix.mute -> "仍在拾音，人声不会从音响播放。"
                    state.phase == Phase.STREAMING -> "已经连上音响，开始唱吧！"
                    state.phase == Phase.READY -> "等待音响接收声音"
                    else -> "请保持两台设备在线。"
                }
                RoleBanner(AudioRole.SENDER, title, message, wideScreen)
                Problem(state.userMessage(bluetooth))
                if (state.phase == Phase.STREAMING || state.phase == Phase.READY) LiveActions(state)
                else StopAction(state, Modifier.fillMaxWidth())
            }, second = {
                if (state.phase == Phase.STREAMING || state.phase == Phase.READY) Panel {
                    InputMeter(state)
                    Heading("人声音量")
                    Slider(value = mix.db.toFloat(), onValueChange = { ctx.setMix(mix.copy(db = it.toInt())) },
                        valueRange = -24f..6f, steps = 29,
                        colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent))
                    EffectChoice(mix) { ctx.setMix(it) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("轻降噪", Modifier.weight(1f))
                        Switch(checked = mix.gate, onCheckedChange = { ctx.setMix(mix.copy(gate = it)) })
                    }
                }
                Hint("唱完请关闭麦克风。静音时麦克风仍在拾音。")
            })
        }
    }
}
