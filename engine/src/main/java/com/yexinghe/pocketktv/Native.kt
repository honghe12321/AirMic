package com.yexinghe.pocketktv

internal object Native {
    init { System.loadLibrary("pocketktv") }
    external fun open(tv: Boolean, shared: Boolean, samples: Int, device: Int, bursts: Int): Long
    external fun close(handle: Long)
    external fun createCodec(send: Boolean): Long
    external fun destroyCodec(handle: Long)
    external fun convert(handle: Long, input: ByteArray): ByteArray?
    external fun read(handle: Long, bytes: ByteArray): Long
    external fun push(handle: Long, index: Int, id: Int, number: Long, arrivalUs: Long, pcm: ByteArray)
    external fun mix(handle: Long, index: Int, id: Int, db: Int, mute: Boolean, effect: Int, gate: Boolean)
    external fun command(handle: Long, seconds: Int)
    external fun stats(handle: Long): IntArray
}

data class Mix(val db: Int = -6, val mute: Boolean = false, val effect: Int = 0, val gate: Boolean = false)
val effects = listOf("原声","小房间","KTV 包厢","大厅","演唱会")

// Only workers use this monitor. Oboe's callback never crosses JNI or acquires it.
internal class Engine(private val config: Config) : AutoCloseable {
    private var handle = 0L
    @Synchronized fun open() {
        close()
        handle = Native.open(config.tv, config.shared, config.profile.samples, config.device, config.bursts)
        check(handle != 0L)
    }
    @Synchronized override fun close() {
        if (handle != 0L) Native.close(handle)
        handle = 0L
    }
    @Synchronized fun stats() = if (handle == 0L) null else Native.stats(handle)
    @Synchronized fun read(bytes: ByteArray) = if (handle == 0L) -1L else Native.read(handle, bytes)
    @Synchronized fun push(index: Int, id: Int, block: Block, us: Long) {
        if (handle != 0L) Native.push(handle, index, id, block.number, us, block.pcm)
    }
    @Synchronized fun mix(index: Int, id: Int, mix: Mix) {
        if (handle != 0L) Native.mix(handle, index, id, mix.db, mix.mute, mix.effect, mix.gate)
    }
    @Synchronized fun command(seconds: Int) {
        if (handle != 0L) Native.command(handle, seconds)
    }
}
