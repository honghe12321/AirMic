package com.yexinghe.pocketktv

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant
import org.bouncycastle.crypto.agreement.jpake.JPAKERound1Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound2Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound3Payload
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters

const val PORT = 38462
private const val MAGIC = 0x504b5456
private const val V = 1
private const val HEADER = 28
private const val TAG = 16
const val MAX_DATAGRAM = HEADER + 960 + TAG

enum class Profile(val samples: Int, val label: String) {
    FAST(120, "极速 · 2.5 ms"), BALANCED(240, "均衡 · 5 ms"), STABLE(480, "稳定 · 10 ms")
}

internal class Aead(secret: ByteArray) {
    private val key = SecretKeySpec(secret, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    fun crypt(encrypt: Boolean, counter: Long, data: ByteArray, aad: ByteArray? = null): ByteArray {
        require(counter >= 0)
        val iv = ByteBuffer.allocate(12).putInt(V).putLong(counter).array()
        cipher.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(data)
    }
}

internal data class Block(val number: Long, val pcm: ByteArray)

internal class AudioCodec(
    private val session: Int, private val stream: Int, private val mode: Profile, key: ByteArray
) {
    private val aes = Aead(key)
    private var lastSent = -1L
    private val size = mode.samples * 2
    init { require(session != 0 && stream in 1..2) }

    fun encode(number: Long, pcm: ByteArray): ByteArray {
        require(number > lastSent && number <= Long.MAX_VALUE / mode.samples && pcm.size == size)
        lastSent = number
        val header = ByteBuffer.allocate(HEADER).putInt(MAGIC).put(V.toByte()).put(1)
            .put(stream.toByte()).put(0).putInt(session).putInt(number.toInt())
            .putLong(number * mode.samples).putShort(size.toShort()).putShort(0).array()
        return header + aes.crypt(true, number, pcm, header)
    }

    fun decode(bytes: ByteArray, length: Int): Block? {
        if (length != HEADER + size + TAG || bytes.size < length) return null
        val b = ByteBuffer.wrap(bytes)
        if (b.int != MAGIC || b.get().toInt() != V || b.get().toInt() != 1 ||
            b.get().toInt() != stream || b.get().toInt() != 0 || b.int != session) return null
        val seq = b.int
        val stamp = b.long
        val number = stamp / mode.samples
        if (stamp < 0 || stamp % mode.samples != 0L || number.toInt() != seq ||
            b.short.toInt() != size || b.short.toInt() != 0) return null
        return try {
            Block(number, aes.crypt(false, number, bytes.copyOfRange(HEADER, length), bytes.copyOf(HEADER)))
        } catch (_: GeneralSecurityException) { null }
    }

    companion object {
        fun streamIndex(bytes: ByteArray, length: Int): Int =
            if (length in HEADER+TAG..MAX_DATAGRAM && length <= bytes.size) bytes[6].toInt()-1 else -1
    }
}

// Reject old and replayed authenticated packets before spectral analysis. Playout
// separately counts packets that have already missed their playback deadline.
internal class ReplayWindow {
    private var highest = -1L
    private var bits = 0L
    @Volatile var duplicates = 0
        private set
    @Volatile var stale = 0
        private set
    fun accept(n: Long): Boolean {
        if (n < 0) return false
        if (n > highest) {
            val delta = n - highest
            bits = if (delta >= 64) 1L else (bits shl delta.toInt()) or 1L
            highest = n
            return true
        }
        if (highest - n >= 64) { stale++; return false }
        val mask = 1L shl (highest - n).toInt()
        if (bits and mask != 0L) { duplicates++; return false }
        bits = bits or mask
        return true
    }
}

internal enum class Op { CONFIG, START, PING, PONG, STOP, DISCONNECT, ERROR, AUDIO }
internal data class Message(
    val op: Op, val a: Int = 0, val b: Int = 0, val c: Int = 0, val d: Int = 0, val text: String = "",
    val payload: ByteArray? = null
)

internal class Control(input: InputStream, output: OutputStream) {
    private val reader = DataInputStream(input)
    private val writer = DataOutputStream(output)
    private lateinit var sendKey: Aead
    private lateinit var receiveKey: Aead
    private var tx = 0L
    private var rx = 0L

    private fun sendNumbers(vararg values: BigInteger) {
        for (value in values) {
            val data = value.toByteArray()
            require(data.size in 1..385)
            writer.writeShort(data.size)
            writer.write(data)
        }
        writer.flush()
    }

    private fun number(): BigInteger {
        val length = reader.readUnsignedShort()
        require(length in 1..385)
        return BigInteger(ByteArray(length).also { reader.readFully(it) })
    }

    // A fresh J-PAKE participant on *every* connection, including reconnects.
    fun pair(tv: Boolean, code: String): ByteArray {
        require(code.matches(Regex("[0-9]{6}")))
        writer.writeInt(MAGIC)
        writer.writeByte(V)
        writer.writeBoolean(tv)
        writer.flush()
        require(reader.readInt() == MAGIC && reader.readUnsignedByte() == V && reader.readBoolean() != tv)
        val peer = if (tv) "mic" else "tv"
        val participant = JPAKEParticipant(if (tv) "tv" else "mic", code.toCharArray())
        val one = participant.createRound1PayloadToSend()
        sendNumbers(one.gx1, one.gx2, *one.knowledgeProofForX1, *one.knowledgeProofForX2)
        fun proof() = arrayOf(number(), number())
        participant.validateRound1PayloadReceived(JPAKERound1Payload(peer, number(), number(), proof(), proof()))
        val two = participant.createRound2PayloadToSend()
        sendNumbers(two.a, *two.knowledgeProofForX2s)
        participant.validateRound2PayloadReceived(JPAKERound2Payload(peer, number(), proof()))
        val material = participant.calculateKeyingMaterial()
        sendNumbers(participant.createRound3PayloadToSend(material).macTag)
        participant.validateRound3PayloadReceived(JPAKERound3Payload(peer, number()), material)
        val hkdf = HKDFBytesGenerator(SHA256Digest())
        hkdf.init(HKDFParameters(material.toByteArray(), null, "PocketKTV/v1".toByteArray()))
        val keys = ByteArray(96).also { hkdf.generateBytes(it, 0, it.size) }
        val down = Aead(keys.copyOfRange(0,32))
        val up = Aead(keys.copyOfRange(32,64))
        sendKey = if (tv) down else up
        receiveKey = if (tv) up else down
        return keys.copyOfRange(64,96)
    }

    fun send(m: Message) {
        val name = if (m.op == Op.AUDIO) requireNotNull(m.payload).also { require(it.size in 1..400) }
            else m.text.take(32).toByteArray()
        val plain = ByteBuffer.allocate(17+name.size).put(m.op.ordinal.toByte())
            .putInt(m.a).putInt(m.b).putInt(m.c).putInt(m.d).put(name).array()
        val data = sendKey.crypt(true, tx++, plain)
        writer.writeShort(data.size)
        writer.write(data)
        writer.flush()
    }

    fun receive(): Message {
        val len = reader.readUnsignedShort()
        require(len in 33..433)
        val data = ByteArray(len).also { reader.readFully(it) }
        val buf = ByteBuffer.wrap(receiveKey.crypt(false, rx++, data))
        val op = Op.entries[buf.get().toInt()]
        val a = buf.int
        val b = buf.int
        val c = buf.int
        val d = buf.int
        if (op == Op.AUDIO) {
            require(buf.remaining() in 1..400)
            return Message(op,a,b,c,d,payload=ByteArray(buf.remaining()).also { buf.get(it) })
        }
        require(buf.remaining() <= 128)
        val label = String(ByteArray(buf.remaining()).also { buf.get(it) }, Charsets.UTF_8)
            .filter { !it.isISOControl() }.take(32)
        return Message(op,a,b,c,d,label)
    }
}
