package com.yexinghe.pocketktv.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yexinghe.pocketktv.*

// Keep socket errors and hardware details on the diagnostic screen.
internal fun SessionState.userMessage(bluetooth: Boolean): String? = when {
    phase == Phase.ERROR -> when {
        bluetooth -> "蓝牙连接失败。请打开蓝牙，确认两台设备已配对，再核对配对码。"
        role == AudioRole.RECEIVER -> "暂时无法播放人声。请检查音响连接，关闭其他接收应用后重试。"
        "配对" in note -> "配对失败，请重新核对音响上的六位数字。"
        "已满" in note -> "麦克风已经连满了，请先断开一支。"
        else -> "没有连上音响，请确认两台设备在同一网络，音响已开启接收。"
    }
    note.isBlank() -> null
    role == AudioRole.RECEIVER -> "手机找不到这台音响时，可以查看地址并手动连接。"
    phase == Phase.RETRY -> "连接中断，正在尝试重新连接。"
    else -> "音响暂时没有收到声音，请检查连接和麦克风权限。"
}

@Composable
internal fun Problem(message: String?) {
    if (!message.isNullOrBlank()) Hint(message, MaterialTheme.colorScheme.error)
}

@Composable
internal fun StopAction(state: SessionState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val label = when {
        state.phase == Phase.STOPPING -> "正在停止"
        state.role == AudioRole.RECEIVER -> "停止接收"
        state.phase == Phase.STREAMING || state.phase == Phase.READY -> "关闭麦克风"
        else -> "取消连接"
    }
    Action(label, modifier, Style.Stop, enabled = state.phase != Phase.STOPPING) { context.stopAudio() }
}

@Composable
internal fun LiveActions(state: SessionState) {
    val context = LocalContext.current
    val mix = state.mix
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Action(when {
            mix.mute -> "恢复人声"
            state.role == AudioRole.RECEIVER -> "全部静音"
            else -> "静音"
        }, Modifier.weight(1f), if (mix.mute) Style.Primary else Style.Soft) {
            context.setMix(mix.copy(mute = !mix.mute))
        }
        StopAction(state, Modifier.weight(1f))
    }
}

@Composable
internal fun EffectChoice(mix: Mix, follow: String? = null, onChange: (Mix) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val names = effects.mapIndexed { i, name ->
        if (i == 0 && follow != null) "跟随手机 · $follow" else name
    }
    Box {
        Action("音效   ${names[mix.effect]}   ⌄", Modifier.fillMaxWidth()) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            names.forEachIndexed { index, name ->
                DropdownMenuItem(
                    text = { Text(if (index == mix.effect) "✓  $name" else name) },
                    onClick = {
                        onChange(mix.copy(effect = index))
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
internal fun DebugStats(state: SessionState) {
    Panel {
        Heading("音频诊断")
        Hint(state.phase.label + if (state.host.isBlank()) "" else "  ·  ${state.host}")
        Problem(state.note)
        if (!state.running) {
            Hint("启动后可查看实时音频、延迟和网络数据。")
            return@Panel
        }
        if (state.route.isNotBlank()) Hint(state.route)
        Text(state.diagnostics())
        Text("总增益 ${state.mix.db} dB")
        if (state.role == AudioRole.SENDER) {
            Text("RTT ${ms(state.rttUs)}  ·  发送 ${state.sentPps} 包/s  ·  已接收 ${state.received}")
        }
        state.tracks.forEachIndexed { i, track ->
            if (track != null) {
                HorizontalDivider()
                Heading("麦克风 ${i+1}")
                Text("${track.mode.label}  ·  ${track.pps} 包/s  ·  RTT ${ms(track.rttUs)}")
                Text("本机 ${track.mix.db} dB  ·  发送端 ${track.remote.db} dB")
                Text(track.diagnostics())
            }
        }
        Hint("Oboe 时间戳只覆盖部分音频路径。端到端延迟需要外部同步录音测量。")
    }
}
