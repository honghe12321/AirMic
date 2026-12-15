package com.yexinghe.pocketktv.mobile.ui.sender

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yexinghe.pocketktv.*
import com.yexinghe.pocketktv.mobile.DevicePreferences
import com.yexinghe.pocketktv.mobile.ui.diagnostics
import com.yexinghe.pocketktv.mobile.ui.ms

@Composable
internal fun SenderScreen(preferences: DevicePreferences, switchRole: () -> Unit) {
    val ctx=LocalContext.current
    val focus=LocalFocusManager.current
    val session by AudioService.ui.collectAsStateWithLifecycle()
    val state = session.forRole(AudioRole.SENDER)
    var history by remember { mutableStateOf(preferences.recentHosts) }
    var ip by rememberSaveable { mutableStateOf(history.firstOrNull().orEmpty()) }
    var code by remember { mutableStateOf("") }
    var profile by rememberSaveable { mutableStateOf(preferences.profile) }
    var bluetooth by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var paired by remember { mutableStateOf(emptyList<Pair<String,String>>()) }
    fun refreshBluetooth() {
        paired=ctx.pairedDevices()
        if (paired.none { it.second==address }) address=paired.firstOrNull()?.second.orEmpty()
    }
    val btPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if(it) refreshBluetooth()
    }
    LaunchedEffect(bluetooth) { if(bluetooth) refreshBluetooth() }
    var retry by rememberSaveable { mutableStateOf(true) }
    var device by rememberSaveable { mutableIntStateOf(0) }
    var debug by rememberSaveable { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyMap<String,String>()) }
    val running=state.running
    DisposableEffect(running,bluetooth) {
        val browse=if (!running && !bluetooth) Discovery(ctx) { found=it }.also { it.start() } else null
        onDispose { browse?.close() }
    }
    LaunchedEffect(state.phase) {
        if(!bluetooth && state.phase==Phase.STREAMING) {
            history = preferences.rememberConnection(state.host, profile)
        }
    }
    fun begin() {
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            warning="请允许使用麦克风后重试"
            return
        }
        warning=""
        ctx.startAudio(Config(
            role = AudioRole.SENDER,
            ip = if (bluetooth) address else ip.trim(),
            code = code,
            profile = if (bluetooth) Profile.STABLE else profile,
            device = device,
            retry = retry,
            bluetooth = bluetooth
        ))
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { begin() }
    BackHandler(debug) { debug=false }
    val palette=MaterialTheme.colorScheme
    Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
        .padding(horizontal=20.dp,vertical=22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            Text(if(debug) "设置与诊断" else "发送端",fontSize=24.sp,fontWeight=FontWeight.Bold)
            Row {
                if (!debug) TextButton(onClick=switchRole) { Text("切换角色") }
                TextButton(onClick={ debug=!debug }) { Text(if(debug) "返回" else "设置与诊断") }
            }
        }
        Text("${state.phase.label}  ·  ${if(running) state.host else "无线麦克风"}",color=palette.primary,fontSize=17.sp)
        if (warning.isNotBlank() || state.note.isNotBlank()) Text(warning.ifBlank { state.note },color=palette.error)
        if (debug) {
            OutlinedButton(enabled=!running,onClick={
                bluetooth=!bluetooth
                if (bluetooth && Build.VERSION.SDK_INT>=31 && !ctx.canUseBluetooth())
                    btPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }) { Text(if(bluetooth) "蓝牙备用 · 切换 Wi-Fi" else "Wi-Fi · 切换蓝牙备用") }
            Text(if(bluetooth) "RFCOMM · Opus 10 ms · 延迟可能较高，请先完成系统配对"
                else "局域网 UDP · 48 kHz / 16 bit / 单声道")
            Text("停止麦克风后可调整输入和分帧",fontSize=13.sp)
            if (!bluetooth) Profile.entries.forEach { p ->
                FilterChip(selected=profile == p, onClick={profile = p},enabled=!running,label={Text(p.label)})
            }
            val inputs=remember { ctx.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS) }
            val choices=listOf(0 to "跟随系统")+inputs.map { it.id to it.description() }
            OutlinedButton(enabled=!running,onClick={
                device=choices[(choices.indexOfFirst { it.first==device }+1)%choices.size].first
            }) { Text("输入 · "+choices.firstOrNull { it.first==device }?.second.orEmpty()) }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Switch(checked=retry,onCheckedChange={retry=it},enabled=!running)
                Text("  网络中断后自动重连")
            }
            Text(state.route)
            Text(state.diagnostics())
            Text("RTT  ${ms(state.rttUs)}  ·  发送 ${state.sentPps} 包/s")
            Text("端到端延迟需外部录音测量。紧急静音由接收端执行。")
        } else {
            if(!running) {
                if (bluetooth) {
                    Text("蓝牙备用 · Opus 10 ms · 可能增加延迟")
                    if(paired.isEmpty()) OutlinedButton(onClick={
                        if (Build.VERSION.SDK_INT>=31 && !ctx.canUseBluetooth())
                            btPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        else refreshBluetooth()
                    }) { Text("请先通过系统配对接收端 · 刷新") }
                    paired.forEach { (name,mac) ->
                        FilterChip(address==mac,{address=mac},{ Text("$name · $mac") })
                    }
                } else {
                    found.forEach { (name,address) ->
                        OutlinedButton(onClick={ ip=address }) { Text("$name  ·  $address") }
                    }
                    OutlinedTextField(value=ip,onValueChange={ ip=it.trim().take(15) },
                        label={ Text("接收端 IPv4 地址") },singleLine=true,modifier=Modifier.fillMaxWidth(),
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                    if(history.size>1) TextButton(onClick={ip=history[(history.indexOf(ip)+1)%history.size]}) {
                        Text("切换最近连接的设备")
                    }
                }
                OutlinedTextField(value=code,onValueChange={ code=it.filter(Char::isDigit).take(6) },
                    label={ Text("接收端的 6 位配对码") },singleLine=true,modifier=Modifier.fillMaxWidth(),
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword))
            }
            Surface(shape=RoundedCornerShape(20.dp)) { InputMeter(state) }
            Button(onClick={
                focus.clearFocus()
                if(running) ctx.stopAudio()
                else {
                    val required=mutableListOf(Manifest.permission.RECORD_AUDIO)
                    if(Build.VERSION.SDK_INT>=33) required.add(Manifest.permission.POST_NOTIFICATIONS)
                    if (required.all { ctx.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED }) begin()
                    else permission.launch(required.toTypedArray())
                }
            },enabled=if(running) state.phase!=Phase.STOPPING else (if(bluetooth) address else ip).isNotBlank() && code.length==6,
                modifier=Modifier.fillMaxWidth().height(64.dp),shape=RoundedCornerShape(18.dp)) {
                Text(if(running) "停止麦克风" else "连接并开启麦克风",fontSize=18.sp,fontWeight=FontWeight.Bold)
            }
            val mix=state.mix
            if(running) {
                FilledTonalButton(onClick={ctx.setMix(mix.copy(mute=!mix.mute))},modifier=Modifier.fillMaxWidth().height(50.dp)) {
                    Text(if(mix.mute) "已静音 · 恢复人声" else "一键静音")
                }
                Text("人声增益    ${mix.db} dB")
                Slider(value=mix.db.toFloat(),onValueChange={ctx.setMix(mix.copy(db=it.toInt()))},
                    valueRange=-24f..6f,steps=29)
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick={ctx.setMix(mix.copy(effect=(mix.effect+1)%effects.size))}) {
                        Text("音效 · ${effects[mix.effect]}")
                    }
                    FilterChip(mix.gate,{ctx.setMix(mix.copy(gate=!mix.gate))},{Text("轻降噪")})
                }
            }
            Text(if (bluetooth) "蓝牙  ·  Opus 48 kHz  ·  10 ms" else "Wi-Fi  ·  PCM 48 kHz  ·  ${profile.label}",fontSize=14.sp,color=palette.primary)
            Text("从低音量开始，麦克风远离接收端扬声器。",fontSize=14.sp)
        }
    }
}
