package com.yexinghe.pocketktv

import android.content.Context
import android.content.Intent

internal const val START = "start"
internal const val STOP = "stop"
internal const val MUTE = "mute"
internal const val COMMAND = "command"
internal const val KICK = "kick"
internal const val MIX = "mix"

fun Context.startAudio(config: Config) {
    startForegroundService(audioStartIntent(config))
}

// These extras are private to the service. They never enter the network protocol.
internal fun Context.audioStartIntent(config: Config) =
    Intent(this, AudioService::class.java).setAction(START).apply {
        putExtra("role", config.role.name)
        putExtra("ip", config.ip)
        putExtra("code", config.code)
        putExtra("profile", config.profile.ordinal)
        putExtra("shared", config.shared)
        putExtra("bursts", config.bursts)
        putExtra("device", config.device)
        putExtra("retry", config.retry)
        putExtra("bluetooth", config.bluetooth)
    }

internal fun Intent.audioConfig(): Config? {
    // Never fall back to microphone capture when the role is missing or invalid.
    val role = AudioRole.entries.find { it.name == getStringExtra("role") } ?: return null
    val profile = Profile.entries.getOrNull(getIntExtra("profile", -1)) ?: return null
    return Config(
        role = role,
        ip = getStringExtra("ip").orEmpty(),
        code = getStringExtra("code").orEmpty(),
        profile = profile,
        shared = getBooleanExtra("shared", false),
        bursts = getIntExtra("bursts", 2),
        device = getIntExtra("device", 0),
        retry = getBooleanExtra("retry", true),
        bluetooth = getBooleanExtra("bluetooth", false)
    )
}

internal fun Context.control(action: String, arg: Int=0) =
    Intent(this, AudioService::class.java).setAction(action).putExtra("arg",arg)
fun Context.stopAudio() { startService(control(STOP)) }
fun Context.tone(seconds: Int) { startService(control(COMMAND,seconds)) }
fun Context.resetProtection() = tone(-1)
fun Context.kick(index: Int) { startService(control(KICK,index)) }
fun Context.setMix(mix: Mix, index: Int = -1) {
    startService(control(MIX,index).putExtra("db",mix.db).putExtra("mute",mix.mute)
        .putExtra("effect",mix.effect).putExtra("gate",mix.gate))
}
