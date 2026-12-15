package com.yexinghe.pocketktv

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class AudioCommandsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun startIntentsPreserveTheRequestedRoleAndOptions() {
        val configs = listOf(
            Config(AudioRole.RECEIVER, shared = true, bursts = 3),
            Config(AudioRole.SENDER, ip = "127.0.0.1", profile = Profile.FAST, device = 7, retry = false),
            Config(AudioRole.RECEIVER, bluetooth = true),
            Config(AudioRole.SENDER, bluetooth = true, profile = Profile.STABLE)
        )
        for (config in configs) {
            assertEquals(config, context.audioStartIntent(config).audioConfig())
        }
    }

    @Test fun malformedCommandsCannotSelectTheMicrophone() {
        val intent = context.audioStartIntent(Config(AudioRole.RECEIVER))
        assertNull(Intent().audioConfig())
        assertNull(Intent(intent).putExtra("role", "unknown").audioConfig())
        assertNull(Intent(intent).putExtra("profile", -1).audioConfig())
        intent.removeExtra("role")
        assertNull(intent.audioConfig())
    }
}
