package com.yexinghe.pocketktv.mobile

import android.content.Context
import androidx.core.content.edit
import com.yexinghe.pocketktv.AudioRole
import com.yexinghe.pocketktv.Profile

// Keep the original file and keys so an upgrade remembers the user's choices.
internal class DevicePreferences(context: Context) {
    private val storage = context.getSharedPreferences("devices", Context.MODE_PRIVATE)

    var role: AudioRole?
        get() = AudioRole.entries.find { it.name == storage.getString("role", null) }
        set(value) = storage.edit { putString("role", value?.name) }

    val profile: Profile
        get() = Profile.entries.getOrNull(storage.getInt("mode", -1)) ?: Profile.BALANCED

    val recentHosts: List<String>
        get() = storage.getString("ips", "").orEmpty().split(',').filter { it.isNotBlank() }

    fun rememberConnection(host: String, profile: Profile): List<String> {
        val hosts = recentHosts.withLatest(host)
        storage.edit {
            putString("ips", hosts.joinToString(","))
            putInt("mode", profile.ordinal)
        }
        return hosts
    }
}

internal fun List<String>.withLatest(host: String): List<String> =
    (listOf(host) + this).filter { it.isNotBlank() }.distinct().take(4)
