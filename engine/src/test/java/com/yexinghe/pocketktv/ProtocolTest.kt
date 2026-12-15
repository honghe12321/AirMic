package com.yexinghe.pocketktv

import org.junit.Assert.*
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class ProtocolTest {
    private val key = ByteArray(32) { it.toByte() }

    @Test fun roundTripAcrossWrap() {
        Profile.entries.forEach { profile ->
            val tx = AudioCodec(1, 2, profile, key)
            val rx = AudioCodec(1, 2, profile, key)
            val payload = ByteArray(profile.samples*2) { it.toByte() }
            for (n in 4294967294L..4294967297L) {
                val data = tx.encode(n, payload)
                assertTrue(data.size<=1004)
                val block = rx.decode(data,data.size)!!
                assertEquals(n,block.number)
                assertArrayEquals(payload,block.pcm)
                assertThrows(IllegalArgumentException::class.java) { tx.encode(n,payload) }
            }
        }
    }

    @Test fun malformedPackets() {
        val codec = AudioCodec(-123,1,Profile.BALANCED,key)
        val b = codec.encode(10,ByteArray(480))
        for (i in b.indices) {
            assertNull(codec.decode(b,i))
            val bad = b.copyOf()
            bad[i]=(bad[i].toInt() xor 1).toByte()
            assertNull(codec.decode(bad,bad.size))
        }
        assertNull(codec.decode(b,Int.MAX_VALUE))
        assertNull(AudioCodec(3,1,Profile.BALANCED,key).decode(b,b.size))
        assertNull(AudioCodec(-123,2,Profile.BALANCED,key).decode(b,b.size))
    }

    @Test fun reorderAndReplay() {
        val window=ReplayWindow()
        listOf(0L,3,2,1,6,80).forEach { assertTrue(window.accept(it)) }
        assertFalse(window.accept(1))
        assertFalse(window.accept(80))
        assertEquals(1,window.stale)
        assertEquals(1,window.duplicates)
    }

    @Test fun slotsAndBackoff() {
        val s=Slots<Any>()
        val a=s.add { Any() }!!
        val b=s.add { Any() }!!
        assertNull(s.add { Any() })
        s.remove(0,b)
        assertSame(a,s.get(0))
        s.remove(0,a)
        assertNotNull(s.add { Any() })
        assertSame(b,s.get(1))
        assertEquals(500L,retryDelay(0))
        assertEquals(8000L,retryDelay(40))
        assertFalse(validIp("255.256.0.4"))
        assertTrue(validIp("192.168.0.4"))
        assertFalse(SessionState().running)
        assertTrue(SessionState(phase=Phase.RETRY).running)
    }

    private fun connect(code: String) {
        ServerSocket(0).use { server ->
            val task = FutureTask {
                server.accept().use {
                    it.soTimeout=5000
                    val tv=Control(it.getInputStream(),it.getOutputStream())
                    val secret=tv.pair(true,"123456")
                    val ping=tv.receive()
                    assertEquals(Op.PING,ping.op)
                    tv.send(ping.copy(op=Op.PONG))
                    secret
                }
            }
            Thread(task).start()
            Socket("127.0.0.1",server.localPort).use {
                it.soTimeout=5000
                val mic=Control(it.getInputStream(),it.getOutputStream())
                val secret=mic.pair(false,code)
                mic.send(Message(Op.PING,33,text="手机"))
                assertEquals(Message(Op.PONG,33,text="手机"),mic.receive())
                assertArrayEquals(secret,task.get(5,TimeUnit.SECONDS))
            }
        }
    }
    @Test fun authenticatedControl() = connect("123456")
    @Test fun wrongPin() { assertThrows(org.bouncycastle.crypto.CryptoException::class.java) { connect("123457") } }
}
