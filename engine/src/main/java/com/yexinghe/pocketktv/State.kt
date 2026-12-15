package com.yexinghe.pocketktv

import kotlin.math.min

enum class AudioRole { SENDER, RECEIVER }

data class Config(
    val tv: Boolean, val ip: String = "", val code: String = "",
    val profile: Profile = Profile.BALANCED, val shared: Boolean = false,
    val bursts: Int = 2, val device: Int = 0, val retry: Boolean = true, val bluetooth: Boolean = false
) {
    val role get() = if (tv) AudioRole.RECEIVER else AudioRole.SENDER
}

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
    val peak get() = (info.firstOrNull() ?: 0) / 1000f
    fun diagnostics(): String {
        if (info.size < 13) return "等待音频"
        val lost = info[4]
        val loss = if (lost+packets > 0) "%.2f%%".format(100.0*lost/(lost+packets)) else "—"
        return "缓冲 ${ms(info[1])} / 目标 ${ms(info[2])}  ·  抖动 ${ms(info[3])}\n" +
            "缺帧 $lost ($loss)   乱序 ${info[5]}   重复 ${info[6]}   过期 ${info[7]}\n" +
            "欠载 ${info[8]}   溢出 ${info[9]}   漂移 ${info[10]} ppm   修正 ${info[11]} ppm\n" +
            if (info[12]>0) "陷波 ${info[12]} Hz" else "啸叫监测中"
    }
}
fun ms(us: Int): String = if (us < 0) "—" else "%.2f ms".format(us/1000.0)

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
    val peak get() = (audio.getOrNull(9) ?: 0)/1000f
    val protected get() = audio.getOrNull(12)==1
    val tone get() = audio.getOrNull(13) ?: 0
    fun diagnostics(): String {
        if (audio.size<16) return "等待 Oboe 音频流"
        val a=audio
        return "${a[0]} Hz · ${a[14]} ch · ${a[1]} 帧/burst · 缓冲 ${a[2]} 帧\n" +
            (if (a[4]==1) "Exclusive" else "Shared") + "  /  " +
            (if (a[5]==1) "LowLatency" else "非低延迟") +
            "   XRun ${if(a[6]<0) "—" else a[6].toString()}\n" +
            "Oboe 时间戳估计 ${ms(a[7])}   回调峰值 ${a[8]} µs\n" +
            "回调 ${a[15]}   采集丢弃 ${a[11]}   重开 $reopens   运行 ${seconds}s"
    }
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
