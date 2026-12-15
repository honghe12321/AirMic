package com.yexinghe.pocketktv

import kotlin.math.min

enum class AudioRole { SENDER, RECEIVER }

data class Config(
    val role: AudioRole,
    val ip: String = "",
    val code: String = "",
    val profile: Profile = Profile.BALANCED,
    val shared: Boolean = false,
    val bursts: Int = 2,
    val device: Int = 0,
    val retry: Boolean = true,
    val bluetooth: Boolean = false
) {
    val isReceiver get() = role == AudioRole.RECEIVER
}

data class Mix(val db: Int = -6, val mute: Boolean = false, val effect: Int = 0, val gate: Boolean = false)
val effects = listOf("原声","小房间","KTV 包厢","大厅","演唱会")

enum class Phase(val label: String) {
    IDLE("已停止"), OPENING("启动音频"), LISTENING("等待手机"), CONNECTING("连接中"),
    PAIRING("正在配对"), READY("等待音频"), STREAMING("传输中"), RETRY("重新连接"),
    STOPPING("正在停止"), ERROR("启动失败")
}

internal fun retryDelay(attempt: Int): Long = min(8000L, 500L shl attempt.coerceIn(0,4))
internal fun validIp(ip: String): Boolean {
    val parts = ip.split('.')
    return parts.size == 4 && parts.all { it.length in 1..3 && it.all(Char::isDigit) && it.toIntOrNull() in 0..255 }
}

data class Track(
    val name: String, val id: Int, val mode: Profile, val mix: Mix = Mix(),
    val remote: Mix = Mix(db=0), val pps: Int = 0, val packets: Int = 0, val rttUs: Int = -1,
    val info: List<Int> = emptyList()
) {
    val notchHz get() = info.getOrNull(12)?.takeIf { it > 0 }
    val peak get() = (info.firstOrNull() ?: 0) / 1000f
}


data class SessionState(
    val phase: Phase = Phase.IDLE, val note: String = "", val host: String = "", val pin: String = "",
    val mix: Mix = Mix(), val tracks: List<Track?> = listOf(null,null),
    val audio: List<Int> = emptyList(), val route: String = "", val seconds: Long = 0,
    val rttUs: Int = -1, val sentPps: Int = 0, val received: Int = 0, val reopens: Int = 0,
    val role: AudioRole? = null
) {
    val running get() = phase != Phase.IDLE && phase != Phase.ERROR
    val activeRole get() = if (running) role else null

    fun forRole(display: AudioRole): SessionState =
        if (role == null || role == display) this else SessionState()
    val exclusive get() = audio.getOrNull(4) == 1
    val peak get() = (audio.getOrNull(9) ?: 0)/1000f
    val protected get() = audio.getOrNull(12)==1
    val tone get() = audio.getOrNull(13) ?: 0
}

internal class Slots<T : Any>(private val capacity: Int = 2) {
    private val entries = MutableList<T?>(capacity) { null }
    @Synchronized fun add(make: (Int) -> T): T? {
        val i = entries.indexOfFirst { it == null }
        if (i == -1) return null
        return make(i).also { entries[i] = it }
    }
    @Synchronized fun get(i: Int) = entries.getOrNull(i)
    @Synchronized fun remove(i: Int, expected: T) {
        if (entries.getOrNull(i) === expected) entries[i] = null
    }
    @Synchronized fun snapshot() = entries.toList()
}
