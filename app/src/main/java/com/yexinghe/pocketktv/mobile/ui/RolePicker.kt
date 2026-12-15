package com.yexinghe.pocketktv.mobile.ui

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yexinghe.pocketktv.AudioRole

@Composable
internal fun RolePicker(previous: AudioRole?, choose: (AudioRole) -> Unit) {
    val television = (LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK) ==
        Configuration.UI_MODE_TYPE_TELEVISION
    val first = remember { FocusRequester() }
    val initial = previous ?: if (television) AudioRole.RECEIVER else AudioRole.SENDER
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment=Alignment.Center) {
        val wide = maxWidth >= 640.dp
        Column(
            Modifier.widthIn(max=840.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal=if (wide) 38.dp else 22.dp, vertical=24.dp)
        ) {
            Text("PocketKTV", color=MaterialTheme.colorScheme.primary, fontWeight=FontWeight.Bold, fontSize=18.sp)
            Spacer(Modifier.height(10.dp))
            Text("这台设备用来做什么？", fontSize=if (wide) 32.sp else 26.sp,
                lineHeight=40.sp, fontWeight=FontWeight.Bold)
            Spacer(Modifier.height(24.dp))
            val card: @Composable (AudioRole, Modifier) -> Unit = { role, modifier ->
                RoleCard(role, modifier.then(if (role == initial) Modifier.focusRequester(first) else Modifier)) {
                    choose(role)
                }
            }
            if (wide) {
                Row(horizontalArrangement=Arrangement.spacedBy(20.dp),modifier=Modifier.height(IntrinsicSize.Min)) {
                    AudioRole.entries.forEach { card(it, Modifier.weight(1f).fillMaxHeight()) }
                }
            } else {
                Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    AudioRole.entries.forEach { card(it, Modifier.fillMaxWidth()) }
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("应用会记住选择。之后可在首页切换角色。",fontSize=14.sp,
                color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    LaunchedEffect(Unit) { first.requestFocus() }
}

@Composable
private fun RoleCard(role: AudioRole, modifier: Modifier, choose: () -> Unit) {
    val sending = role == AudioRole.SENDER
    val palette = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(22.dp)
    val accent = if (focused) palette.onPrimary else palette.primary
    val ink = if (focused) palette.onPrimary else palette.onSurface
    Column(
        modifier.onFocusChanged { focused = it.isFocused }.clip(shape)
            .background(if(focused) palette.primary else palette.surface)
            .border(1.dp, if(focused) palette.primary else palette.outlineVariant, shape)
            .clickable(role=Role.Button,onClick=choose).padding(22.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp)
    ) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            if (sending) {
                androidx.compose.material3.Icon(
                    painterResource(com.yexinghe.pocketktv.R.drawable.ic_mic),
                    contentDescription=null, modifier=Modifier.size(36.dp),tint=accent
                )
            } else {
                Canvas(Modifier.size(36.dp)) {
                    val u = size.width/32f
                    drawRoundRect(accent,Offset(2*u,5*u),Size(28*u,19*u),
                        androidx.compose.ui.geometry.CornerRadius(3*u),style=Stroke(2.4f*u))
                    drawLine(accent,Offset(11*u,28*u),Offset(21*u,28*u),2.4f*u,StrokeCap.Round)
                    listOf(3,8,12,6,3).forEachIndexed { i,h ->
                        val x = (8+4*i)*u
                        drawLine(accent,Offset(x,(14.5f-h*.5f)*u),Offset(x,(14.5f+h*.5f)*u),2*u,StrokeCap.Round)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text("→",color=accent,fontSize=27.sp)
        }
        Text(if (sending) "发送端" else "接收端",color=ink,fontSize=24.sp,fontWeight=FontWeight.Bold)
        Text(if (sending) "把这台设备当作无线麦克风，发送人声。" else "接收并播放人声，调节音量和混响。",
            fontSize=16.sp,lineHeight=24.sp,color=ink.copy(alpha=.84f))
    }
}
