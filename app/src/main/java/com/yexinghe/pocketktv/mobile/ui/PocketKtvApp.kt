package com.yexinghe.pocketktv.mobile.ui

import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yexinghe.pocketktv.AudioRole
import com.yexinghe.pocketktv.AudioService
import com.yexinghe.pocketktv.mobile.DevicePreferences
import com.yexinghe.pocketktv.mobile.ui.receiver.ReceiverScreen
import com.yexinghe.pocketktv.mobile.ui.sender.SenderScreen
import com.yexinghe.pocketktv.stopAudio

// A notification can reopen the activity while a session is starting or stopping.
// Keep its controls visible until all audio resources have been released.
internal fun displayedRole(active: AudioRole?, selected: AudioRole?, choosing: Boolean): AudioRole? =
    active ?: selected.takeUnless { choosing }

@Composable
internal fun PocketKtvApp(window: Window, preferences: DevicePreferences, background: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(preferences.role) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var confirmStop by rememberSaveable { mutableStateOf(false) }
    val session = AudioService.ui.collectAsStateWithLifecycle()
    val active by remember(session) { derivedStateOf { session.value.activeRole } }
    val displayed = displayedRole(active, selected, choosing)
    val switch: () -> Unit = {
        if (AudioService.ui.value.activeRole == null) choosing = true else confirmStop = true
    }

    val dark = isSystemInDarkTheme()
    val lightBars = displayed != AudioRole.RECEIVER && !dark
    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }
    val colors = if (dark) darkColorScheme(
        primary = Color(0xFF62E3C4), background = Color(0xFF0D151B),
        surface = Color(0xFF15232B), onPrimary = Color(0xFF082B24)
    ) else lightColorScheme(
        primary = Color(0xFF006B59), background = Color(0xFFF1F6F6), surface = Color.White
    )
    MaterialTheme(colorScheme = colors) {
        Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
            when (displayed) {
                null -> {
                    BackHandler(selected != null) { choosing = false }
                    RolePicker(selected) { role ->
                        preferences.role = role
                        selected = role
                        choosing = false
                    }
                }
                AudioRole.SENDER -> SenderScreen(preferences, switch)
                AudioRole.RECEIVER -> ReceiverScreen(switch, background)
            }
        }
        if (confirmStop) {
            AlertDialog(
                onDismissRequest = { confirmStop = false },
                title = { Text("停止并切换角色？") },
                text = {
                    Text(if (displayed == AudioRole.RECEIVER) "接收将停止，已连接的麦克风会断开。"
                        else "麦克风将停止采集，当前连接会断开。")
                },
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
}
