package com.yexinghe.pocketktv.mobile

import android.content.Context
import android.os.Bundle
import android.view.Window
import androidx.core.view.WindowCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yexinghe.pocketktv.AudioRole
import com.yexinghe.pocketktv.AudioService
import com.yexinghe.pocketktv.stopAudio
import com.yexinghe.pocketktv.tv.ReceiverScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(
                primary=Color(0xFF62E3C4),background=Color(0xFF0D151B),surface=Color(0xFF15232B),
                onPrimary=Color(0xFF082B24)) else lightColorScheme(primary=Color(0xFF006B59),
                background=Color(0xFFF1F6F6),surface=Color.White)
            MaterialTheme(colorScheme=colors) {
                Surface(color=colors.background,modifier=Modifier.fillMaxSize()) {
                    PocketKtv(window) { moveTaskToBack(true) }
                }
            }
        }
    }
}

@Composable
private fun PocketKtv(window: Window, background: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { context.getSharedPreferences("devices", Context.MODE_PRIVATE) }
    var selected by remember {
        val saved = settings.getString("role", null)
        mutableStateOf(AudioRole.entries.firstOrNull { it.name == saved })
    }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var confirmStop by rememberSaveable { mutableStateOf(false) }
    // The service owns the active role, including a launch from its notification.
    // Keep that screen until shutdown has released the recorder, stream and sockets.
    val session = AudioService.ui.collectAsStateWithLifecycle()
    val active by remember(session) { derivedStateOf { session.value.activeRole } }
    val displayed = active ?: selected.takeUnless { choosing }
    val light = displayed != AudioRole.RECEIVER && !isSystemInDarkTheme()
    SideEffect {
        WindowCompat.getInsetsController(window,window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
    val switch: () -> Unit = {
        if (AudioService.ui.value.activeRole == null) choosing = true else confirmStop = true
    }

    when (displayed) {
        null -> {
            BackHandler(selected != null) { choosing = false }
            RolePicker(selected) { role ->
                settings.edit { putString("role", role.name) }
                selected = role
                choosing = false
                confirmStop = false
            }
        }
        AudioRole.SENDER -> SenderScreen(switch)
        AudioRole.RECEIVER -> ReceiverScreen(switch, background)
    }
    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("停止并切换角色？") },
            text = { Text(if (displayed == AudioRole.RECEIVER) "接收将停止，已连接的麦克风会断开。"
                else "麦克风将停止采集，当前连接会断开。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmStop = false
                    choosing = true
                    if (AudioService.ui.value.running) context.stopAudio()
                }) { Text("停止并切换") }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("取消") } }
        )
    }
}
