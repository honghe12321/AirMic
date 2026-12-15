package com.yexinghe.pocketktv.mobile.ui

import com.yexinghe.pocketktv.SessionState
import com.yexinghe.pocketktv.Track

internal fun ms(us: Int): String = if (us < 0) "—" else "%.2f ms".format(us/1000.0)

internal fun Track.diagnostics(): String {
    if (info.size < 13) return "等待音频"
    val lost = info[4]
    val loss = if (lost+packets > 0) "%.2f%%".format(100.0*lost/(lost+packets)) else "—"
    return "缓冲 ${ms(info[1])} / 目标 ${ms(info[2])}  ·  抖动 ${ms(info[3])}\n" +
        "缺帧 $lost ($loss)   乱序 ${info[5]}   重复 ${info[6]}   过期 ${info[7]}\n" +
        "欠载 ${info[8]}   溢出 ${info[9]}   漂移 ${info[10]} ppm   修正 ${info[11]} ppm\n" +
        if (info[12]>0) "陷波 ${info[12]} Hz" else "啸叫监测中"
}

internal fun SessionState.diagnostics(): String {
    if (audio.size<16) return "等待 Oboe 音频流"
    val a=audio
    return "${a[0]} Hz · ${a[14]} ch · ${a[1]} 帧/burst · 缓冲 ${a[2]} 帧\n" +
        (if (a[4]==1) "Exclusive" else "Shared") + "  /  " +
        (if (a[5]==1) "LowLatency" else "非低延迟") +
        "   XRun ${if(a[6]<0) "—" else a[6].toString()}\n" +
        "Oboe 时间戳估计 ${ms(a[7])}   回调峰值 ${a[8]} µs\n" +
        "回调 ${a[15]}   采集丢弃 ${a[11]}   重开 $reopens   运行 ${seconds}s"
}
