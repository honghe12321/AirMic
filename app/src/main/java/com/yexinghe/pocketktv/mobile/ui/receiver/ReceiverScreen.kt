package com.yexinghe.pocketktv.mobile.ui.receiver

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import com.yexinghe.pocketktv.*
import com.yexinghe.pocketktv.mobile.ui.diagnostics

@Composable
internal fun ReceiverScreen(switchRole: () -> Unit, background: () -> Unit) {
    MaterialTheme(colorScheme=darkColorScheme()) { Console(switchRole, background) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Console(switchRole: () -> Unit, background: () -> Unit) {
    val ctx=LocalContext.current
    val session by AudioService.ui.collectAsStateWithLifecycle()
    val state = session.forRole(AudioRole.RECEIVER)
    val compact = LocalConfiguration.current.screenWidthDp < 720
    var debug by rememberSaveable { mutableStateOf(false) }
    var bluetooth by rememberSaveable { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var shared by rememberSaveable { mutableStateOf(false) }
    var bursts by rememberSaveable { mutableIntStateOf(2) }
    val first=remember { FocusRequester() }
    val running=state.running
    val start={
        denied=bluetooth && !ctx.canUseBluetooth()
        if (!denied) ctx.startAudio(Config(
            role = AudioRole.RECEIVER,
            shared = shared,
            bursts = bursts,
            bluetooth = bluetooth
        ))
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { start() }
    BackHandler { if(debug) debug=false else background() }
    Column(Modifier.fillMaxSize().background(Color(0xFF0B1520)).safeDrawingPadding()
        .verticalScroll(rememberScrollState()).padding(horizontal=if(compact) 18.dp else 34.dp,vertical=22.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (debug) "音频诊断" else if(compact) "接收端" else "接收端   /   人声调音台",color=Color.White,
                    fontSize=24.sp,fontWeight=FontWeight.Bold)
                Line(if(compact) state.phase.label else "${state.phase.label}    ${state.host}",mint,17)
            }
            if (state.pin.isNotBlank() && !compact) {
                Line("配对码   ",muted,17)
                Text(state.pin,color=mint,letterSpacing=4.sp,fontWeight=FontWeight.Bold,fontSize=32.sp)
            }
        }
        if (compact && state.pin.isNotBlank()) {
            Line("配对码   ${state.pin}",mint,26)
            Line(state.host,Color.White,17)
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Key(if(running) "停止接收" else "开启接收",Modifier.focusRequester(first)) {
                if (running) ctx.stopAudio()
                else {
                    val needed=mutableListOf<String>()
                    if (Build.VERSION.SDK_INT>=33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        !=PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.POST_NOTIFICATIONS)
                    if (bluetooth && Build.VERSION.SDK_INT>=31 && !ctx.canUseBluetooth())
                        needed.add(Manifest.permission.BLUETOOTH_CONNECT)
                    if (needed.isEmpty()) start() else permission.launch(needed.toTypedArray())
                }
            }
            if(running) {
                Key(if(state.mix.mute) "恢复人声" else "全部静音") { ctx.setMix(state.mix.copy(mute=!state.mix.mute)) }
                Key(if(state.tone>0) "停止测音 ${state.tone}s" else "测音 30 秒") { ctx.tone(if(state.tone>0) 0 else 30) }
                Key(if(debug) "调音台" else "诊断") { debug=!debug }
                Key("后台运行") { background() }
            } else {
                Key(if(bluetooth) "蓝牙备用" else "Wi-Fi") { bluetooth=!bluetooth; denied=false }
                Key(if(shared) "强制共享" else "独占优先") { shared=!shared }
                Key("输出缓冲  × $bursts") { bursts=bursts%4+1 }
            }
            Key("切换角色") { switchRole() }
        }
        if (denied) Line("请允许连接附近设备",alert)
        if (bluetooth) Line("蓝牙 RFCOMM · 单麦克风 · Opus 10 ms · 延迟可能较高，请先通过系统完成配对",alert)
        if (state.note.isNotEmpty()) Line(state.note,alert)
        if (state.protected) {
            Line("保护已静音。请降低音量并远离扬声器。",alert,18)
            Key("手动复位") { ctx.resetProtection() }
        }
        if (!running) {
            if (!bluetooth) Line("调低音量后开启接收。在另一台设备上选择发送端，搜索本机或输入 IP 和配对码。",Color.White,18)
            Line("播放伴奏时如人声中断，请尝试强制共享。输出缓冲按设备的 framesPerBurst 设置。")
            Line("选择“测音 30 秒”后切到音乐应用，检查后台混播。")
        } else {
            if (debug) {
                Line(state.diagnostics(),Color.White,16)
                Line("未申请音频焦点 · 时间戳估计仅覆盖 Oboe 可见路径，声学延迟需外部录音。")
            } else {
                val m=state.mix
                FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Line("总人声    ${m.db} dB",Color.White,18)
                    Key("−") { ctx.setMix(m.copy(db=(m.db-2).coerceAtLeast(-30))) }
                    Key("＋") { ctx.setMix(m.copy(db=(m.db+2).coerceAtMost(0))) }
                    val notch=state.tracks.firstNotNullOfOrNull { it?.notchHz }
                    Line(if(notch==null) "啸叫保护开启" else "陷波 $notch Hz",if(notch==null) mint else alert)
                }
            }
            val tracks=state.tracks.take(if (bluetooth) 1 else 2)
            if (compact) {
                tracks.forEachIndexed { i,t -> MixerChannel(i,t,debug,Modifier.fillMaxWidth()) }
            } else {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                    tracks.forEachIndexed { i,t -> MixerChannel(i,t,debug,Modifier.weight(1f)) }
                }
            }
            if (debug) Key("返回调音台") { debug=false; first.requestFocus() }
            if(state.audio.isNotEmpty()) Line("输出   ${state.route}    ·    ${if (state.exclusive) "独占" else "共享"}")
        }
    }
    LaunchedEffect(Unit) { first.requestFocus() }
}
