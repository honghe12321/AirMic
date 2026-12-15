package com.yexinghe.pocketktv.mobile.ui.receiver

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import com.yexinghe.pocketktv.*
import com.yexinghe.pocketktv.mobile.ui.diagnostics
import com.yexinghe.pocketktv.mobile.ui.ms

internal val mint=Color(0xFF73E6C3)
internal val muted=Color(0xFFB4C6D5)
internal val alert=Color(0xFFFF9D83)
private val card=Color(0xFF172636)

@Composable
internal fun Key(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    if ((LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK) != Configuration.UI_MODE_TYPE_TELEVISION) {
        // TV buttons rely on remote key events. A phone used as a receiver also needs touch.
        androidx.compose.material3.Button(
            onClick=onClick, modifier=modifier.heightIn(min=46.dp),
            colors=androidx.compose.material3.ButtonDefaults.buttonColors(containerColor=Color(0xFF2C435A)),
            contentPadding=PaddingValues(horizontal=12.dp, vertical=8.dp)
        ) { androidx.compose.material3.Text(text, color=Color.White, fontSize=15.sp) }
        return
    }
    Button(onClick=onClick,modifier=modifier.heightIn(min=40.dp),
        colors=ButtonDefaults.colors(containerColor=Color(0xFF2C435A),contentColor=Color.White,
            focusedContainerColor=mint,focusedContentColor=Color(0xFF08231F)),
        contentPadding=PaddingValues(horizontal=13.dp,vertical=7.dp)) {
        Text(text,fontSize=15.sp,maxLines=1)
    }
}

@Composable
internal fun Line(text: String,color: Color=muted,size:Int=15) {
    Text(text,color=color,fontSize=size.sp,lineHeight=(size+6).sp)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MixerChannel(index:Int,track:Track?,debug:Boolean,modifier: Modifier) {
    val ctx=LocalContext.current
    Column(modifier.background(card,RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("0${index+1}    ${track?.name ?: "等待麦克风"}",fontSize=20.sp,fontWeight=FontWeight.Bold,
            maxLines=1,overflow=TextOverflow.Ellipsis,color=if(track==null) muted else Color.White)
        if (track==null) {
            Line("在发送端输入上方配对码")
            return@Column
        }
        val m=track.mix
        val level=track.peak.coerceIn(0f,1f)
        Box(Modifier.fillMaxWidth().height(7.dp).background(Color(0xFF314355))) {
            Box(Modifier.fillMaxWidth(level).fillMaxHeight().background(if(level>.88f) alert else mint))
        }
        Line("${track.mode.label} · ${track.pps} 包/s · RTT ${ms(track.rttUs)}",if(track.pps==0) alert else muted,14)
        if (track.remote.mute) Line("发送端已静音",alert)
        if (debug) {
            Line(track.diagnostics())
        } else {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Key("−") { ctx.setMix(m.copy(db=(m.db-2).coerceAtLeast(-30)),index) }
                Box(Modifier.height(46.dp),contentAlignment=Alignment.Center) { Line("${m.db} dB",Color.White,17) }
                Key("＋") { ctx.setMix(m.copy(db=(m.db+2).coerceAtMost(6)),index) }
                Key(if(m.mute) "恢复" else "静音") { ctx.setMix(m.copy(mute=!m.mute),index) }
            }
            FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Key(if(m.effect==0) "跟随发送端 · ${effects[track.remote.effect]}" else effects[m.effect]) {
                    ctx.setMix(m.copy(effect=(m.effect+1)%effects.size),index)
                }
                Key("断开") { ctx.kick(index) }
            }
        }
    }
}
