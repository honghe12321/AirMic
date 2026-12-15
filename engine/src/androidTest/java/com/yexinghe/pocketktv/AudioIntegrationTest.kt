package com.yexinghe.pocketktv

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

class AudioIntegrationTest {
    private fun sine(hz: Int, size: Int): ByteArray {
        val out=ByteBuffer.allocate(size*2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(size) { out.putShort((1600*sin(2*Math.PI*hz*it/48000)).toInt().toShort()) }
        return out.array()
    }

    @Test fun opusRoundTrip() {
        val encoder=Native.createCodec(true)
        val decoder=Native.createCodec(false)
        assertTrue(encoder!=0L && decoder!=0L)
        try {
            repeat(50) {
                val packet=Native.convert(encoder,sine(800,480))!!
                assertTrue(packet.size in 1..400)
                val audio=Native.convert(decoder,packet)!!
                assertEquals(960,audio.size)
                assertTrue(audio.any { b -> b.toInt()!=0 })
            }
            assertNull(Native.convert(encoder,ByteArray(12)))
            assertNull(Native.convert(decoder,ByteArray(401)))
        } finally {
            Native.destroyCodec(encoder)
            Native.destroyCodec(decoder)
        }
    }

    // Only run on a dedicated test device. Emits two quiet tones and never opens input.
    @Test fun twoAuthenticatedSendersThroughOboe() = runBlocking(Dispatchers.IO) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val cfg=Config(AudioRole.RECEIVER, shared = true)
        val engine=Engine(cfg)
        val state=MutableStateFlow(SessionState())
        val session=TransportSession(context,cfg,engine,state)
        val loopback=InetAddress.getByName("127.0.0.1")
        engine.open()
        session.controls()
        val server=launch { session.run() }
        try {
            val pin=withTimeout(5000) { state.first { it.pin.isNotEmpty() }.pin }
            val senders=listOf(400,800).map { frequency ->
                launch {
                    Socket(loopback,PORT).use { socket ->
                        socket.soTimeout=7000
                        val c=Control(socket.getInputStream().buffered(),socket.getOutputStream().buffered())
                        val key=c.pair(false,pin)
                        c.send(Message(Op.CONFIG,1,48000,16,1,"tone$frequency"))
                        val m=c.receive()
                        assertEquals(Op.START,m.op)
                        val codec=AudioCodec(m.a,m.b,Profile.BALANCED,key)
                        val pcm=sine(frequency,240)
                        DatagramSocket().use { udp ->
                            var n=0L
                            while(isActive) {
                                val data=codec.encode(n++,pcm)
                                udp.send(DatagramPacket(data,data.size,loopback,PORT))
                                if (n%50==0L) {
                                    c.send(Message(Op.PING))
                                    assertEquals(Op.PONG,c.receive().op)
                                }
                                delay(5)
                            }
                        }
                    }
                }
            }
            withTimeout(15000) {
                do {
                    delay(120)
                    val s=engine.stats()!!
                    session.refresh(s)
                } while (s[9]==0 || s[16]==0 || s[29]==0 || state.value.tracks.any { (it?.packets ?: 0)<60 })
            }
            assertEquals(2,state.value.tracks.filterNotNull().map { it.id }.distinct().size)
            state.value=state.value.copy(mix=Mix(mute=true))
            session.controls()
            delay(300)
            engine.stats()
            delay(200)
            assertEquals(0,engine.stats()!![9])
            senders.forEach { it.cancelAndJoin() }
        } finally {
            server.cancel()
            session.stop()
            server.join()
            engine.close()
        }
    }
}
