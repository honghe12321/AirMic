package com.yexinghe.pocketktv.mobile.ui.sender

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yexinghe.pocketktv.SessionState
import com.yexinghe.pocketktv.mobile.ui.ms
import kotlin.math.log10

@Composable
internal fun InputMeter(state: SessionState) {
    var history by remember { mutableStateOf(emptyList<Float>()) }
    LaunchedEffect(state.audio) {
        history=if(state.audio.isEmpty()) emptyList() else (history+state.peak).takeLast(56)
    }
    val color=MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text("输入电平",fontWeight=FontWeight.Bold)
            Text(if (state.peak>0) "%.1f dBFS".format(20*log10(state.peak)) else "— dBFS")
        }
        Canvas(Modifier.fillMaxWidth().height(76.dp)) {
            val step=size.width/56
            for(i in 0 until 56) {
                val peak=history.getOrNull(i-56+history.size) ?: 0f
                val level=if (peak>0) (1+log10(peak)/3).coerceIn(0f,1f) else 0f
                val x=(i+.5f)*step
                drawLine(if(peak>.92f) Color(0xFFFC7864) else color.copy(alpha=if(peak>0) 1f else .22f),
                    Offset(x,center.y-level*center.y*.9f),Offset(x,center.y+level*center.y*.9f),
                    step*.54f, StrokeCap.Round)
            }
        }
        Text("RTT  ${ms(state.rttUs)}     发送  ${state.sentPps} 包/s     已接收 ${state.received}",
            fontSize=12.sp)
    }
}
