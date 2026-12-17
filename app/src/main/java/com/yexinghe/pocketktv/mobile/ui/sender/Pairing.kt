package com.yexinghe.pocketktv.mobile.ui.sender

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yexinghe.pocketktv.mobile.ui.*
import kotlinx.coroutines.delay

// Never silently move a pending pairing to another discovered device.
internal fun networkTarget(manual: Boolean, ip: String, picked: String, found: Collection<String>): String =
    when {
        manual -> ip.trim()
        picked.isNotEmpty() -> picked.takeIf { it in found }.orEmpty()
        else -> found.distinct().singleOrNull().orEmpty()
    }

internal fun validAddress(value: String): Boolean {
    val parts = value.split('.')
    return parts.size == 4 && parts.all { part ->
        part.length in 1..3 && part.all { it in '0'..'9' } && part.toInt() in 0..255
    }
}

@Composable
internal fun NetworkChoice(
    found: Map<String, String>, selected: String, select: (String) -> Unit,
    manual: Boolean, toggleManual: () -> Unit, ip: String, editIp: (String) -> Unit,
    history: List<String>, refresh: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Heading(if (manual) "手动连接" else "附近的音响")
        Spacer(Modifier.weight(1f))
        Action(if (manual) "自动查找" else "手动连接", style = Style.Quiet, onClick = toggleManual)
    }
    if (manual) {
        Hint("在音响的配对码下方点“查看地址”，将地址填在这里。")
        OutlinedTextField(
            value = ip, onValueChange = { value -> editIp(value.filter { it == '.' || it in '0'..'9' }.take(15)) },
            label = { Text("音响地址") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        )
        if (history.size > 1) Action("切换最近的地址") {
            editIp(history[(history.indexOf(ip) + 1) % history.size])
        }
    } else if (found.isEmpty()) {
        var waiting by remember { mutableStateOf(true) }
        LaunchedEffect(waiting) {
            if (waiting) { delay(8000); waiting = false }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (waiting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(if (waiting) "正在查找音响…" else "还没找到音响", Modifier.weight(1f))
            if (!waiting) Action("重新查找", style = Style.Soft) {
                waiting = true
                refresh()
            }
        }
        Hint("请在另一台设备上选“当音响”，开启接收，并连上同一个 Wi-Fi。")
    } else {
        found.forEach { (name, host) ->
            val active = host == selected
            val display = name.removePrefix("PocketKTV · ").ifBlank { "音响" }
            Action(if (active) "✓  $display" else display, Modifier.fillMaxWidth(),
                if (active) Style.Primary else Style.Soft) { select(host) }
        }
        if (selected.isEmpty()) Hint("请选择要连接的音响。")
    }
}

@Composable
internal fun PairingForm(code: String, update: (String) -> Unit, targetReady: Boolean, connect: () -> Unit) {
    Panel {
        Heading("输入音响上的配对码")
        OutlinedTextField(
            value = code, onValueChange = { update(it.filter { ch -> ch in '0'..'9' }.take(6)) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "六位配对码" },
            singleLine = true, shape = RoundedCornerShape(16.dp),
            placeholder = {
                Text("6 位数字", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            textStyle = LocalTextStyle.current.copy(fontSize = 26.sp, letterSpacing = 7.sp,
                textAlign = TextAlign.Center, fontWeight = FontWeight.Bold),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
        )
        Action("连接并开麦", Modifier.fillMaxWidth(), Style.Primary, enabled = targetReady && code.length == 6,
            onClick = connect)
    }
}
