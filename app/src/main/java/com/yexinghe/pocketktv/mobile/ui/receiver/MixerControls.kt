package com.yexinghe.pocketktv.mobile.ui.receiver

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yexinghe.pocketktv.*
import com.yexinghe.pocketktv.mobile.ui.*

@Composable
internal fun VoiceVolume(label: String, mix: Mix, slot: Int = -1) {
    val context = LocalContext.current
    val top = if (slot == -1) 0 else 6
    val fraction = (mix.db + 30f) / (top + 30f)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Action("−") { context.setMix(mix.copy(db = (mix.db - 2).coerceAtLeast(-30)), slot) }
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.weight(1f).height(7.dp))
        Action("＋") { context.setMix(mix.copy(db = (mix.db + 2).coerceAtMost(top)), slot) }
    }
}

@Composable
internal fun MixerChannel(index: Int, track: Track) {
    val ctx = LocalContext.current
    val mix = track.mix
    var confirm by remember(track.id) { mutableStateOf(false) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(36.dp).background(lavender, CircleShape), contentAlignment = Alignment.Center) {
                Text("${index + 1}", color = roleInk, fontWeight = FontWeight.Bold)
            }
            Text(track.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Action(if (mix.mute) "恢复" else "静音") { ctx.setMix(mix.copy(mute = !mix.mute), index) }
        }
        LinearProgressIndicator(progress = { track.peak.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp), color = MaterialTheme.colorScheme.tertiary)
        if (track.remote.mute) Hint("手机已静音，请在手机上恢复。")
        else if (track.pps == 0) Hint("正在等待麦克风的声音…")
        VoiceVolume("音量", mix, index)
        EffectChoice(mix, follow = effects[track.remote.effect]) { ctx.setMix(it, index) }
        Action("断开麦克风", Modifier.align(Alignment.End), Style.Quiet) { confirm = true }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("断开这支麦克风？") },
            text = { Text("断开后，其他麦克风可以继续唱。下次连接请使用新的配对码。") },
            confirmButton = {
                TextButton(onClick = { confirm = false; ctx.kick(index) }) { Text("断开") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } }
        )
    }
}
