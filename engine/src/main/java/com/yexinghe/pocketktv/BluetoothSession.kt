package com.yexinghe.pocketktv

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.bouncycastle.crypto.CryptoException
import java.io.IOException
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.locks.LockSupport

fun Context.canUseBluetooth() = Build.VERSION.SDK_INT<31 ||
    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
fun Context.pairedDevices(): List<Pair<String,String>> {
    if (!canUseBluetooth()) return emptyList()
    return getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
        .map { (it.name ?: "蓝牙设备") to it.address }
}

private class Opus(send: Boolean) : AutoCloseable {
    private val handle=Native.createCodec(send).also { check(it!=0L) { "Opus 初始化失败" } }
    fun convert(bytes: ByteArray) = Native.convert(handle,bytes) ?: throw IOException("Opus 编解码失败")
    override fun close() = Native.destroyCodec(handle)
}

// RFCOMM is an ordered stream. Interleave bounded, independently authenticated
// audio and control records, using exactly one writer in each direction.
@SuppressLint("MissingPermission")
internal class BluetoothSession(
    private val context: Context, private val config: Config, private val engine: Engine,
    private val ui: MutableStateFlow<SessionState>, private val resources: Resources
) {
    private val uuid = UUID.fromString("41c9d650-912c-4850-95b8-394b885d715d")
    private val rng = SecureRandom()
    @Volatile private var current: BluetoothSocket?=null
    @Volatile private var deadline = Long.MAX_VALUE
    @Volatile private var packets = 0
    @Volatile var capturing=false
        private set
    private var previous = 0
    private var last = nowUs()

    fun disconnect() {
        ui.update { it.copy(pin=(100000+rng.nextInt(900000)).toString()) }
        current?.let { resources.release(it) }
    }

    fun controls() {
        val s=ui.value
        engine.mix(-1,0,if(config.isReceiver) s.mix else Mix(db=0,mute=s.mix.mute))
        val track=s.tracks[0] ?: return
        val remote=track.remote
        engine.mix(0,track.id,track.mix.copy(db=(track.mix.db+remote.db).coerceIn(-36,6),
            mute=track.mix.mute || remote.mute, effect=track.mix.effect.takeIf { it>0 } ?: remote.effect,
            gate=remote.gate || track.mix.gate))
    }

    fun refresh(a: IntArray) {
        val now=nowUs()
        if(now-last<1000000) return
        val count=packets
        val rate=(((count-previous).coerceAtLeast(0))*1000000L/(now-last)).toInt()
        last=now
        previous=count
        ui.update { s ->
            val track=s.tracks[0]
            if (track==null) s.copy(sentPps=rate)
            else s.copy(tracks=listOf(track.copy(pps=rate,packets=count,info=a.slice(16..28)),null))
        }
    }

    suspend fun run() = coroutineScope {
        check(context.canUseBluetooth()) { "请允许连接附近的设备" }
        val adapter=context.getSystemService(BluetoothManager::class.java)?.adapter
        check(adapter!=null && adapter.isEnabled) { "请打开系统蓝牙并完成系统配对" }
        val listener=if (config.isReceiver) resources.own(adapter.listenUsingRfcommWithServiceRecord("PocketKTV",uuid)) else null
        val watchdog=launch {
            while (isActive) {
                delay(500)
                if (nowUs()>deadline) current?.let { resources.release(it) }
            }
        }
        if(config.isReceiver) ui.update { it.copy(pin=(100000+rng.nextInt(900000)).toString()) }
        var retries=0
        try {
            while (isActive) {
                val socket=if (listener!=null) {
                    ui.update { it.copy(phase=Phase.LISTENING) }
                    resources.own(listener.accept())
                } else {
                    ui.update { it.copy(phase=Phase.CONNECTING,host="蓝牙 · ${config.ip}") }
                    val device=adapter.bondedDevices.firstOrNull { it.address==config.ip }
                    checkNotNull(device) { "请先在系统设置中配对电视" }
                    resources.own(device.createRfcommSocketToServiceRecord(uuid))
                }
                current=socket
                deadline=nowUs()+15000000
                try {
                    if (!config.isReceiver) socket.connect()
                    ui.update { it.copy(phase=Phase.PAIRING,note="") }
                    val c=Control(socket.inputStream.buffered(),socket.outputStream.buffered())
                    c.pair(config.isReceiver,if(config.isReceiver) ui.value.pin else config.code)
                    packets=0
                    if (config.isReceiver) receive(c) else send(c)
                } catch (e: Exception) {
                    ensureActive()
                    if (!config.isReceiver && (e !is IOException || !config.retry || retries>=4)) {
                        if (e is CryptoException) error("请核对蓝牙配对码")
                        throw e
                    }
                    Log.i("PocketKTV","RFCOMM closed: ${e.javaClass.simpleName}")
                } finally {
                    deadline=Long.MAX_VALUE
                    current=null
                    resources.release(socket)
                    if(config.isReceiver) {
                        engine.mix(0,0,Mix(mute=true))
                        ui.update { it.copy(tracks=listOf(null,null)) }
                    } else {
                        capturing=false
                        engine.close()
                    }
                }
                ui.update { it.copy(phase=Phase.RETRY) }
                delay(if(config.isReceiver) 1200L else retryDelay(retries++))
            }
        } finally { watchdog.cancel() }
    }

    private suspend fun receive(c: Control) {
        val m=c.receive()
        require(m.op==Op.CONFIG && m.a==480 && m.b==48000)
        val id=rng.nextInt(Int.MAX_VALUE-1)+1
        ui.update { it.copy(phase=Phase.READY,tracks=listOf(Track(m.text,id,Profile.STABLE),null)) }
        controls()
        c.send(Message(Op.START,id,1,480,48000))
        var previousNumber=-1L
        Opus(false).use { decoder ->
            while(currentCoroutineContext().isActive) {
                deadline=nowUs()+4500000
                val data=c.receive()
                when(data.op) {
                    Op.AUDIO -> {
                        val n=(data.a.toLong() shl 32) or (data.b.toLong() and 0xffffffffL)
                        require(n>previousNumber && n<=Long.MAX_VALUE/480)
                        previousNumber=n
                        engine.push(0,id,Block(n,decoder.convert(requireNotNull(data.payload))),nowUs())
                        if (packets++==0) ui.update { it.copy(phase=Phase.STREAMING) }
                    }
                    Op.PING -> {
                        require(data.a in -24..6 && data.b in 0..3 && data.c in effects.indices)
                        val remote=Mix(data.a,data.b and 1!=0,data.c,data.b and 2!=0)
                        ui.update { s -> s.copy(tracks=listOf(s.tracks[0]?.copy(remote=remote,rttUs=data.d),null)) }
                        controls()
                        c.send(Message(Op.PONG,packets))
                    }
                    else -> return
                }
            }
        }
    }

    private suspend fun send(c: Control) {
        c.send(Message(Op.CONFIG,480,48000,text=Build.MODEL))
        val reply=c.receive()
        require(reply.op==Op.START && reply.c==480 && reply.d==48000)
        engine.open()
        controls()
        capturing=true
        val pcm=ByteArray(960)
        var rtt=-1
        var previous=-1L
        var number=-1L
        Opus(true).use { encoder ->
            while (currentCoroutineContext().isActive) {
                val source=engine.read(pcm)
                if(source<0) { LockSupport.parkNanos(800000); continue }
                number+=if(source>previous) source-previous else 1
                previous=source
                c.send(Message(Op.AUDIO,(number ushr 32).toInt(),number.toInt(),payload=encoder.convert(pcm)))
                if (++packets%50==1) {
                    val mix=ui.value.mix
                    val start=nowUs()
                    c.send(Message(Op.PING,mix.db,(if(mix.mute) 1 else 0)+(if(mix.gate) 2 else 0),mix.effect,rtt))
                    val ack=c.receive()
                    require(ack.op==Op.PONG)
                    rtt=(nowUs()-start).toInt()
                    deadline=nowUs()+4500000
                    ui.update { it.copy(phase=Phase.STREAMING,received=ack.a,rttUs=rtt) }
                }
            }
        }
    }
}
