package com.yexinghe.pocketktv.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yexinghe.pocketktv.AudioRole

@Composable
internal fun RolePicker(previous: AudioRole?, choose: (AudioRole) -> Unit) {
    val wide = wideScreen
    val initial = previous ?: if (television) AudioRole.RECEIVER else AudioRole.SENDER
    Box(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
        .padding(horizontal = if (wide) 38.dp else 20.dp, vertical = 24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = if (wide) 980.dp else 520.dp).fillMaxWidth()) {
            Brand()
            Spacer(Modifier.height(if (wide) 22.dp else 36.dp))
            Text("这台设备怎么用？", fontSize = if (wide) 36.sp else 30.sp,
                lineHeight = 44.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Hint("两台设备连上同一个 Wi-Fi，就能一起唱。")
            Spacer(Modifier.height(24.dp))
            val card: @Composable (AudioRole, Modifier) -> Unit = { role, modifier ->
                RoleCard(role, modifier.then(if (role == initial) Modifier.firstControl() else Modifier)) { choose(role) }
            }
            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    AudioRole.entries.forEach { card(it, Modifier.weight(1f)) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    AudioRole.entries.forEach { card(it, Modifier.fillMaxWidth()) }
                }
            }
            Spacer(Modifier.height(22.dp))
            Hint("以后可以在首页切换角色。")
        }
    }
}

@Composable
private fun RoleCard(role: AudioRole, modifier: Modifier, choose: () -> Unit) {
    val sending = role == AudioRole.SENDER
    val wide = wideScreen
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(28.dp)
    val accent = if (sending) lavender else seafoam
    val focusColor = Color(0xFF5432CF)
    BoxWithConstraints(
        modifier.onFocusChanged { focused = it.isFocused }.clip(shape).background(accent)
            .then(if (focused) Modifier.border(5.dp, focusColor, shape) else Modifier)
            .clickable(role = Role.Button, onClick = choose)
    ) {
        val artWidth = (maxWidth * .42f).coerceAtMost(182.dp)
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, top = 20.dp, end = 8.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (sending) "当麦克风" else "当音响", color = roleInk,
                    fontSize = if (wide) 28.sp else 24.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(5.dp))
                Text(if (sending) "拿着这台设备唱歌" else "用这台设备播放人声",
                    color = roleInk.copy(alpha = .8f), fontSize = if (wide) 17.sp else 15.sp, lineHeight = 22.sp)
                Spacer(Modifier.height(20.dp))
                Canvas(Modifier.size(38.dp).background(if (focused) focusColor else roleInk, CircleShape).padding(10.dp)) {
                    val u = size.width/18f
                    fun stroke(x: Float, y: Float) = drawLine(Color.White, Offset(x*u,y*u), Offset(16*u,9*u),
                        2.1f*u, StrokeCap.Round)
                    stroke(2f,9f)
                    stroke(10f,3f)
                    stroke(10f,15f)
                }
            }
            RoleArt(role, Modifier.size(artWidth))
        }
    }
}
