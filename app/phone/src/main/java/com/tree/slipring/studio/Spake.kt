package com.tree.slipring.studio

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Turns a six-digit pairing code into a strong shared key without ever sending the code: SPAKE2 on edwards25519,
 * exactly as Android's wireless debugging does it. The phone is always the client.
 */
class Spake(password: ByteArray, private val client: Boolean = true, random: SecureRandom = SecureRandom()) {
    private val hash = sha512(password)
    private val scalar: BigInteger
    private val secret: BigInteger
    /** What to send to the other side. */
    val message: ByteArray

    init {
        // The scalar is moved up by multiples of the group order until it divides by eight, as BoringSSL does
        var s = fromLittle(hash).mod(ORDER)
        var step = ORDER
        for (bit in 0..2) { if (s.testBit(bit)) s = s.add(step); step = step.shiftLeft(1) }
        scalar = s
        secret = fromLittle(ByteArray(64).also(random::nextBytes)).mod(ORDER).shiftLeft(3)
        message = encode(add(times(secret, BASE), times(scalar, if (client) M else N)))
    }

    /** The shared key, once the other side's message is here. */
    fun key(theirs: ByteArray): ByteArray {
        val mask = times(scalar, if (client) N else M)
        val shared = encode(times(secret, add(decode(theirs), Point(P.subtract(mask.x), mask.y, mask.z, P.subtract(mask.t)))))
        val digest = MessageDigest.getInstance("SHA-512")
        val first = if (client) message else theirs
        val second = if (client) theirs else message
        for (part in listOf(CLIENT, SERVER, first, second, shared, hash)) {
            digest.update(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(part.size.toLong()).array())
            digest.update(part)
        }
        return digest.digest()
    }

    private class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    private companion object {
        val CLIENT = "adb pair client\u0000".toByteArray()
        val SERVER = "adb pair server\u0000".toByteArray()
        val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
        val ORDER: BigInteger = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))
        val D: BigInteger = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
        val ROOT: BigInteger = BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
        val BASE = decode(ByteArray(32) { if (it == 0) 0x58 else 0x66 })
        val M = seeded("M")
        val N = seeded("N")

        fun sha512(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(b)
        fun fromLittle(b: ByteArray) = BigInteger(1, b.reversedArray())

        /** The two public mask points, derived from their published seeds. */
        fun seeded(name: String): Point {
            var v = "edwards25519 point generation seed ($name)".toByteArray()
            while (true) {
                v = MessageDigest.getInstance("SHA-256").digest(v)
                runCatching { decode(v) }.onSuccess { return it }
            }
        }

        fun decode(b: ByteArray): Point {
            require(b.size == 32)
            val y = fromLittle(b).clearBit(255)
            val yy = y.multiply(y).mod(P)
            val xx = yy.subtract(BigInteger.ONE).multiply(D.multiply(yy).add(BigInteger.ONE).modInverse(P)).mod(P)
            var x = xx.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P)
            if (x.multiply(x).subtract(xx).mod(P).signum() != 0) x = x.multiply(ROOT).mod(P)
            require(x.multiply(x).subtract(xx).mod(P).signum() == 0) { "Not a point" }
            if (x.testBit(0) != (b[31].toInt() and 0x80 != 0)) x = P.subtract(x).mod(P)
            return Point(x, y.mod(P), BigInteger.ONE, x.multiply(y).mod(P))
        }

        fun encode(p: Point): ByteArray {
            val i = p.z.modInverse(P)
            val x = p.x.multiply(i).mod(P)
            val y = p.y.multiply(i).mod(P)
            val out = ByteArray(32)
            y.toByteArray().reversedArray().forEachIndexed { k, v -> if (k < 32) out[k] = v }
            if (x.testBit(0)) out[31] = (out[31].toInt() or 0x80).toByte()
            return out
        }

        fun add(p: Point, q: Point): Point {
            val a = p.y.subtract(p.x).multiply(q.y.subtract(q.x)).mod(P)
            val b = p.y.add(p.x).multiply(q.y.add(q.x)).mod(P)
            val c = p.t.multiply(q.t).multiply(D).shiftLeft(1).mod(P)
            val d = p.z.multiply(q.z).shiftLeft(1).mod(P)
            val e = b.subtract(a); val f = d.subtract(c); val g = d.add(c); val h = b.add(a)
            return Point(e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P))
        }

        fun times(n: BigInteger, p: Point): Point {
            var out = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
            for (i in n.bitLength() - 1 downTo 0) { out = add(out, out); if (n.testBit(i)) out = add(out, p) }
            return out
        }
    }
}

/** Seals the last step of pairing with the shared key (AES-128-GCM; each side counts its own messages). */
class Seal(shared: ByteArray) {
    private val key: SecretKeySpec
    private var sent = 0L
    private var got = 0L

    init {
        fun mac(k: ByteArray, m: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); doFinal(m) }
        key = SecretKeySpec(mac(mac(ByteArray(32), shared), "adb pairing_auth aes-128-gcm key".toByteArray() + 1).copyOf(16), "AES")
    }

    private fun run(mode: Int, count: Long, data: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(mode, key, GCMParameterSpec(128, ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putLong(count).array()))
        doFinal(data)
    }

    fun lock(data: ByteArray) = run(Cipher.ENCRYPT_MODE, sent++, data)
    fun open(data: ByteArray) = run(Cipher.DECRYPT_MODE, got++, data)
}
