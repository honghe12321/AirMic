package com.yexinghe.pocketktv.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.yexinghe.pocketktv.mobile.ui.PocketKtvApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = DevicePreferences(this)
        setContent {
            PocketKtvApp(window, preferences) { moveTaskToBack(true) }
        }
    }
}
