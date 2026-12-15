package com.yexinghe.pocketktv

import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.bouncycastle.crypto.CryptoException
import java.io.Closeable
import java.io.IOException
import java.net.*
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport

internal fun nowUs() = SystemClock.elapsedRealtimeNanos()/1000

internal interface AudioTransport : Closeable {
    fun send(data: ByteArray)
    fun receive(packet: DatagramPacket)
}

internal class UdpAudioTransport(remote: InetAddress? = null) : AudioTransport {
    private val udp = if (remote == null) DatagramSocket(PORT) else DatagramSocket()
    init {
        if (remote!=null) udp.connect(remote, PORT)
        udp.soTimeout = 500
    }
    override fun send(data: ByteArray) = udp.send(DatagramPacket(data,data.size))
    override fun receive(packet: DatagramPacket) = udp.receive(packet)
    override fun close() = udp.close()
}

// Closing the sockets also unblocks a worker already inside a blocking read.
internal class Resources : Closeable {
    private val handles = HashSet<Closeable>()
    private var stopped = false
    @Synchronized fun <T:Closeable> own(value: T): T {
        if (stopped) { value.close(); throw CancellationException("Stopped") }
        handles.add(value)
        return value
    }
    @Synchronized fun release(value: Closeable) {
        handles.remove(value)
        runCatching { value.close() }.onFailure { Log.w("PocketKTV","Close",it) }
    }
    @Synchronized override fun close() {
        stopped = true
        handles.toList().forEach { release(it) }
    }
}

internal class TransportSession(
    context: android.content.Context,
    val config: Config,
    private val engine: Engine,
    private val ui: MutableStateFlow<SessionState>
) {
    private class Peer(val slot: Int, val id: Int, val socket: Socket, val codec: AudioCodec) {
        val window = ReplayWindow()
        val packets = AtomicInteger()
        var lastCount = 0
        @Volatile var lastTime = 0L
    }
    private val seats = Slots<Peer>()
    private val resources = Resources()
    private val bluetooth = if(config.bluetooth) BluetoothSession(context,config,engine,ui,resources) else null
    private val random = SecureRandom()
    private val sent = AtomicInteger()
    private var previousSent = 0
    private var lastUpdate = nowUs()
    private val activePairing = AtomicInteger()
    @Volatile private var lastFailure = 0L
    @Volatile private var authenticated = false
    @Volatile private var captureActive = false

    fun stop() = resources.close()
    fun disconnect(slot: Int) {
        bluetooth?.let { it.disconnect(); return }
        seats.get(slot)?.let { peer ->
            // Invalidate a kicked device's code before allowing a retry.
            ui.update { it.copy(pin=newPin()) }
            resources.release(peer.socket)
        }
    }
    private fun newPin() = (100000+random.nextInt(900000)).toString()
    private fun channel(socket: Socket): Control {
        socket.soTimeout = 10000
        socket.tcpNoDelay = true
        return Control(socket.getInputStream().buffered(),socket.getOutputStream().buffered())
    }
    private fun updateTrack(i: Int, id: Int, change: (Track?) -> Track?) {
        ui.update { s ->
            val old = s.tracks[i]
            if (old != null && old.id != id) s
            else s.copy(tracks = s.tracks.toMutableList().also { it[i] = change(old) })
        }
    }
    private fun applyMix(index: Int, t: Track) {
        val local = t.mix
        val remote = t.remote
        engine.mix(index,t.id,local.copy(
            db=(local.db+remote.db).coerceIn(-36,6), mute=local.mute || remote.mute,
            effect=if (local.effect==0) remote.effect else local.effect,
            gate=local.gate || remote.gate
        ))
    }
    @Synchronized fun controls() {
        bluetooth?.let { it.controls(); return }
        val state=ui.value
        engine.mix(-1,0,if (config.isReceiver) state.mix else Mix(db=0,mute=state.mix.mute))
        if (config.isReceiver) state.tracks.forEachIndexed { i,t -> if (t!=null) applyMix(i,t) }
    }

    suspend fun run() {
        try {
            if (bluetooth != null) bluetooth.run() else if (config.isReceiver) serve() else connect()
        } catch (e: IOException) {
            // Closing the listener interrupts accept(). Distinguish a requested
            // shutdown from a transport error while this session is still active.
            currentCoroutineContext().ensureActive()
            throw e
        }
    }
    private suspend fun serve() = coroutineScope {
        val udp = resources.own(UdpAudioTransport())
        val server = resources.own(ServerSocket())
        server.reuseAddress = true
        server.bind(InetSocketAddress(PORT),4)
        server.soTimeout = 500
        ui.update { it.copy(phase=Phase.LISTENING,pin=newPin()) }
        launch { onPacketThread { receive(udp) } }
        while (isActive) {
            val socket = try { resources.own(server.accept()) } catch (_:SocketTimeoutException) { continue }
            if (nowUs()-lastFailure < 1200000 || activePairing.get()>=2) {
                resources.release(socket)
                continue
            }
            activePairing.incrementAndGet()
            launch {
                try { accept(socket) }
                catch (e: Exception) {
                    if (isActive && !socket.isClosed) Log.i("PocketKTV","Peer left: ${e.javaClass.simpleName}")
                } finally { resources.release(socket) }
            }
        }
    }

    private fun accept(socket: Socket) {
        val ctrl: Control
        val peer: Peer
        val name: String
        val mode: Profile
        try {
            ctrl = channel(socket)
            val code = ui.value.pin
            val key = ctrl.pair(true,code)
            val request = ctrl.receive()
            require(code==ui.value.pin && request.op==Op.CONFIG && request.b==48000 && request.c==16 && request.d==1)
            name = request.text.ifBlank { "麦克风" }
            mode = Profile.entries[request.a]
            val id = random.nextInt(Int.MAX_VALUE-1)+1
            val seat = seats.add { i -> Peer(i,id,socket,AudioCodec(id,i+1,mode,key)) }
            if (seat == null) { ctrl.send(Message(Op.ERROR,text="两个麦克风已连接")); return }
            peer = seat
        } catch (e:Exception) {
            lastFailure=nowUs()
            throw e
        } finally { activePairing.decrementAndGet() }
        val i=peer.slot
        try {
            socket.soTimeout = 4500
            updateTrack(i,peer.id) { Track(name,peer.id,mode) }
            controls()
            ctrl.send(Message(Op.START,peer.id,i+1,mode.ordinal,48000))
            while (!socket.isClosed) {
                val m=ctrl.receive()
                if (m.op==Op.STOP) break
                require(m.op==Op.PING && m.a in -24..6 && m.b in 0..3 && m.c in effects.indices)
                val remote=Mix(m.a,m.b and 1!=0,m.c,m.b and 2!=0)
                updateTrack(i,peer.id) { it?.copy(remote=remote,rttUs=m.d) }
                ui.value.tracks[i]?.let { applyMix(i,it) }
                ctrl.send(Message(Op.PONG,peer.packets.get()))
            }
        } finally {
            synchronized(this) {
                updateTrack(i,peer.id) { null }
                engine.mix(i,0,Mix(mute=true))
            }
            seats.remove(i,peer)
        }
    }

    // Keep receive/decrypt and capture/send off the shared coroutine worker pool.
    // The dispatcher owns this thread and retires it on each session teardown.
    private suspend fun onPacketThread(block: suspend () -> Unit) {
        java.util.concurrent.Executors.newSingleThreadExecutor { task ->
            Thread({
                runCatching { android.os.Process.setThreadPriority(-8) }
                    .onFailure { Log.i("PocketKTV","Using default packet thread priority") }
                task.run()
            }, "PocketKTV-packets")
        }.asCoroutineDispatcher().use { dispatcher ->
            withContext(dispatcher) {
                try { block() } catch (e: IOException) {
                    ensureActive()
                    throw e
                }
            }
        }
    }

    private suspend fun receive(udp: AudioTransport) {
        val bytes = ByteArray(MAX_DATAGRAM+1)
        val packet = DatagramPacket(bytes,bytes.size)
        while (currentCoroutineContext().isActive) {
            packet.length=bytes.size
            try { udp.receive(packet) } catch (_:SocketTimeoutException) { continue }
            val us=nowUs()
            val peer = seats.get(AudioCodec.streamIndex(bytes,packet.length)) ?: continue
            if (peer.socket.inetAddress != packet.address) continue
            val block=peer.codec.decode(bytes,packet.length) ?: continue
            if (!peer.window.accept(block.number)) continue
            peer.packets.incrementAndGet()
            peer.lastTime = us
            engine.push(peer.slot,peer.id,block,us)
        }
    }

    private suspend fun connect() {
        require(validIp(config.ip)) { "请填写电视的 IPv4 地址" }
        var attempts = 0
        while (currentCoroutineContext().isActive) {
            try {
                ui.update { it.copy(phase=Phase.CONNECTING,host=config.ip,note="",received=0,rttUs=-1) }
                call()
            } catch (e:CryptoException) {
                error("配对失败，请核对电视配对码")
            } catch (e:IOException) {
                currentCoroutineContext().ensureActive()
                if (!config.retry || (!authenticated && attempts>=3)) throw e
                ui.update { it.copy(phase=Phase.RETRY,note="连接中断，请检查网络和电视接收状态") }
                delay(retryDelay(attempts++))
            }
        }
    }

    private suspend fun call() {
        val socket = resources.own(Socket())
        try {
            socket.connect(InetSocketAddress(config.ip, PORT),3000)
            val ctrl = channel(socket)
            ui.update { it.copy(phase=Phase.PAIRING) }
            val key = ctrl.pair(false,config.code)
            ctrl.send(Message(Op.CONFIG,config.profile.ordinal,48000,16,1,Build.MODEL))
            val reply = ctrl.receive()
            check(reply.op==Op.START && reply.c==config.profile.ordinal && reply.d==48000) { reply.text.ifEmpty { "电视未接受音频参数" } }
            authenticated = true
            socket.soTimeout = 3500
            val codec = AudioCodec(reply.a,reply.b,config.profile,key)
            val udp = resources.own(UdpAudioTransport(socket.inetAddress))
            try {
                currentCoroutineContext().ensureActive()
                engine.open()
                controls()
                captureActive = true
                ui.update { it.copy(phase=Phase.READY) }
                coroutineScope {
                    launch { onPacketThread { transmit(codec,udp) } }
                    var rtt = -1
                    var count = 0
                    var empty = 0
                    while(isActive) {
                        val mix=ui.value.mix
                        val start=nowUs()
                        ctrl.send(Message(Op.PING,mix.db,(if(mix.mute) 1 else 0)+(if(mix.gate) 2 else 0),mix.effect,rtt))
                        val pong=ctrl.receive()
                        if (pong.op!=Op.PONG) throw IOException("连接已结束")
                        rtt=(nowUs()-start).toInt()
                        empty=if (count==pong.a) empty+1 else 0
                        count=pong.a
                        ui.update { it.copy(rttUs=rtt,received=count,
                            phase=if(count>0 && empty<3) Phase.STREAMING else Phase.READY,
                            note=if(empty>=3) "电视未收到新音频，请检查 UDP 和麦克风" else "") }
                        delay(400)
                    }
                }
            } finally {
                captureActive=false
                engine.close()
                resources.release(udp)
            }
        } finally { resources.release(socket) }
    }

    private suspend fun transmit(codec: AudioCodec, udp: AudioTransport) {
        val pcm=ByteArray(config.profile.samples*2)
        var previous = -1L
        var number = -1L
        val context = currentCoroutineContext()
        while(context.isActive) {
            val source=engine.read(pcm)
            if (source<0) {
                LockSupport.parkNanos(450000)
                continue
            }
            // Preserve gaps, but never reuse a nonce after a device route restart.
            number += if (source>previous) source-previous else 1
            previous = source
            udp.send(codec.encode(number,pcm))
            sent.incrementAndGet()
        }
    }

    fun refresh(a: IntArray) {
        bluetooth?.let { it.refresh(a); return }
        val now = nowUs()
        val interval = now-lastUpdate
        val tick = interval >= 1000000
        if (tick) {
            lastUpdate = now
            val count=sent.get()
            val pps=((count-previousSent)*1000000L/interval).toInt()
            previousSent=count
            ui.update { it.copy(sentPps=pps) }
        }
        if (!config.isReceiver) return
        val peers=seats.snapshot()
        peers.forEachIndexed { index,p ->
            if (p==null) return@forEachIndexed
            val total=p.packets.get()
            val pps=((total-p.lastCount)*1000000L/interval.coerceAtLeast(1)).toInt()
            if (tick) p.lastCount=total
            val data=a.slice(16+13*index until 29+13*index).toMutableList()
            data[6]+=p.window.duplicates
            data[7]+=p.window.stale
            updateTrack(index,p.id) { it?.copy(pps=if(tick) pps else it.pps,packets=total,info=data) }
        }
        val phase = when {
            peers.any { it!=null && it.lastTime>0 && now-it.lastTime<1200000 } -> Phase.STREAMING
            peers.any { it!=null } -> Phase.READY
            else -> Phase.LISTENING
        }
        ui.update { it.copy(phase=phase) }
    }

    fun reopen() {
        if (bluetooth != null) {
            if (config.isReceiver || bluetooth.capturing) { engine.open(); controls() }
            return
        }
        if (!config.isReceiver && !captureActive) return
        engine.open()
        controls()
        ui.update { it.copy(reopens=it.reopens+1) }
    }
}
