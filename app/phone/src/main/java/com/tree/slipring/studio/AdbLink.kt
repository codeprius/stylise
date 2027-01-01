package com.tree.slipring.studio

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Date
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.pkcs.RSAPublicKey
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import org.bouncycastle.crypto.params.RSAPrivateCrtKeyParameters
import org.bouncycastle.tls.Certificate
import org.bouncycastle.tls.CertificateEntry
import org.bouncycastle.tls.CertificateRequest
import org.bouncycastle.tls.CipherSuite
import org.bouncycastle.tls.DefaultTlsClient
import org.bouncycastle.tls.ProtocolVersion
import org.bouncycastle.tls.SignatureScheme
import org.bouncycastle.tls.TlsAuthentication
import org.bouncycastle.tls.TlsClientProtocol
import org.bouncycastle.tls.TlsCredentials
import org.bouncycastle.tls.TlsServerCertificate
import org.bouncycastle.tls.crypto.TlsCryptoParameters
import org.bouncycastle.tls.crypto.impl.bc.BcDefaultTlsCredentialedSigner
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto

/** The watch does not know this phone yet. */
class NotPaired(cause: Throwable? = null) : IOException("Not paired", cause)

/** The code was mistyped or has run out. */
class WrongCode(cause: Throwable? = null) : IOException("Wrong code", cause)

/** This phone's own key. The watch remembers its public half after pairing, so pairing happens once. */
class AdbKey(file: File, private val name: String = "Stylise") {
    val key: RSAPrivateCrtKey
    val certificate: ByteArray

    init {
        val saved = runCatching { read(file.readBytes()) }.getOrNull()
        key = saved ?: (KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private as RSAPrivateCrtKey)
            .also { file.writeBytes(it.encoded) }
        certificate = selfSigned()
    }

    private fun read(b: ByteArray) = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(b)) as RSAPrivateCrtKey

    private fun selfSigned(): ByteArray {
        val algorithm = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)
        val who = X500Name("CN=Stylise")
        val body = V3TBSCertificateGenerator().run {
            setSerialNumber(ASN1Integer(BigInteger.ONE))
            setSignature(algorithm)
            setIssuer(who)
            setSubject(who)
            setStartDate(Time(Date(0)))
            setEndDate(Time(Date(2_145_916_800_000)))      // 2038
            setSubjectPublicKeyInfo(SubjectPublicKeyInfo(AlgorithmIdentifier(PKCSObjectIdentifiers.rsaEncryption, DERNull.INSTANCE), RSAPublicKey(key.modulus, key.publicExponent)))
            generateTBSCertificate()
        }
        val signature = Signature.getInstance("SHA256withRSA").run { initSign(key); update(body.encoded); sign() }
        return DERSequence(arrayOf(body, algorithm, DERBitString(signature))).encoded
    }

    /** The public half in the form Android keeps in its list of known computers. */
    fun publicLine(): ByteArray {
        val n = key.modulus
        val word = BigInteger.ONE.shiftLeft(32)
        val out = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
        fun little(v: BigInteger) { val b = v.toByteArray().reversedArray(); out.put(b, 0, minOf(b.size, 256)); out.put(ByteArray(256 - minOf(b.size, 256))) }
        out.putInt(64)
        out.putInt(word.subtract(n.mod(word).modInverse(word)).toInt())
        little(n)
        little(BigInteger.ONE.shiftLeft(4096).mod(n))
        out.putInt(key.publicExponent.toInt())
        return Base64.getEncoder().encode(out.array()) + " $name\u0000".toByteArray()
    }
}

/** TLS 1.3 with this phone's certificate. The watch checks us; we check the watch through the pairing code. */
private class Tls(input: InputStream, output: OutputStream, key: AdbKey) {
    private val protocol = TlsClientProtocol(input, output)
    var exported = ByteArray(0)
        private set
    val input: InputStream get() = protocol.inputStream
    val output: OutputStream get() = protocol.outputStream

    init {
        val crypto = BcTlsCrypto(SecureRandom())
        protocol.connect(object : DefaultTlsClient(crypto) {
            override fun getSupportedVersions(): Array<ProtocolVersion> = ProtocolVersion.TLSv13.only()
            override fun getSupportedCipherSuites() = intArrayOf(CipherSuite.TLS_AES_128_GCM_SHA256, CipherSuite.TLS_AES_256_GCM_SHA384, CipherSuite.TLS_CHACHA20_POLY1305_SHA256)
            override fun notifyHandshakeComplete() {
                super.notifyHandshakeComplete()
                exported = context.exportKeyingMaterial("adb-label\u0000", null, 64)
            }
            override fun getAuthentication() = object : TlsAuthentication {
                override fun notifyServerCertificate(certificate: TlsServerCertificate) = Unit
                override fun getClientCredentials(request: CertificateRequest): TlsCredentials {
                    val k = key.key
                    val secret = RSAPrivateCrtKeyParameters(k.modulus, k.publicExponent, k.privateExponent, k.primeP, k.primeQ, k.primeExponentP, k.primeExponentQ, k.crtCoefficient)
                    val own = Certificate(request.certificateRequestContext, arrayOf(CertificateEntry(crypto.createCertificate(key.certificate), null)))
                    return BcDefaultTlsCredentialedSigner(TlsCryptoParameters(context), crypto, secret, own, SignatureScheme.getSignatureAndHashAlgorithm(SignatureScheme.rsa_pss_rsae_sha256))
                }
            }
        })
    }
}

object AdbPairing {
    private const val PEER = 8192

    /** Introduces this phone to the watch with the code it is showing. */
    fun pair(address: InetSocketAddress, code: String, key: AdbKey) {
        Socket().use { socket ->
            socket.connect(address, 8_000)
            socket.soTimeout = 15_000
            val tls = Tls(socket.getInputStream(), socket.getOutputStream(), key)
            val input = DataInputStream(tls.input)
            fun send(type: Int, body: ByteArray) {
                tls.output.write(ByteBuffer.allocate(6 + body.size).put(1).put(type.toByte()).putInt(body.size).put(body).array())
                tls.output.flush()
            }
            fun receive(type: Int, most: Int): ByteArray {
                val version = input.readUnsignedByte()
                val got = input.readUnsignedByte()
                val size = input.readInt()
                if (version != 1 || got != type || size !in 1..most) throw IOException("Unexpected answer while pairing")
                return ByteArray(size).also(input::readFully)
            }

            val spake = Spake(code.toByteArray() + tls.exported)
            send(0, spake.message)
            val seal = Seal(spake.key(receive(0, 64)))
            try {
                val line = key.publicLine()
                send(1, seal.lock(ByteArray(PEER).also { line.copyInto(it, 1) }))
                seal.open(receive(1, PEER * 2))       // only opens if both sides used the same code
            } catch (e: GeneralSecurityException) {
                throw WrongCode(e)
            } catch (e: IOException) {
                throw WrongCode(e)
            }
        }
    }
}

/** A connection to a watch that knows this phone. */
class AdbLink(address: InetSocketAddress, key: AdbKey) : AutoCloseable {
    private val socket = Socket()
    private val input: DataInputStream
    private val output: OutputStream
    private val most: Int
    private var next = 1

    private class Packet(val command: Int, val a: Int, val b: Int, val body: ByteArray)

    init {
        try {
            socket.connect(address, 8_000)
            socket.soTimeout = 15_000
            socket.tcpNoDelay = true
            val plainIn = DataInputStream(socket.getInputStream())
            write(socket.getOutputStream(), CNXN, VERSION, MOST, "host::features=cmd,shell_v2".toByteArray())
            val first = read(plainIn)
            if (first.command != STLS) throw IOException("The watch answered in an older way")
            write(socket.getOutputStream(), STLS, STLS_VERSION, 0, ByteArray(0))
            val hello: Packet
            try {
                val tls = Tls(plainIn, socket.getOutputStream(), key)
                input = DataInputStream(tls.input)
                output = tls.output
                hello = read(input)
            } catch (e: java.net.SocketTimeoutException) {
                throw e
            } catch (e: IOException) {
                throw NotPaired(e)
            }
            if (hello.command != CNXN) throw IOException("The watch did not accept the connection")
            most = minOf(hello.b, 256 * 1024)
        } catch (e: Throwable) {
            socket.close()
            throw e
        }
    }

    private fun write(to: OutputStream, command: Int, a: Int, b: Int, body: ByteArray, size: Int = body.size) {
        var sum = 0
        for (i in 0 until size) sum += body[i].toInt() and 0xff
        val head = ByteBuffer.allocate(24 + size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command).putInt(a).putInt(b).putInt(size).putInt(sum).putInt(command.inv()).put(body, 0, size)
        to.write(head.array())
        to.flush()
    }

    private fun read(from: DataInputStream): Packet {
        val head = ByteBuffer.wrap(ByteArray(24).also(from::readFully)).order(ByteOrder.LITTLE_ENDIAN)
        val command = head.getInt(); val a = head.getInt(); val b = head.getInt(); val size = head.getInt()
        head.getInt()
        if (head.getInt() != command.inv() || size !in 0..MOST) throw IOException("Garbled answer from the watch")
        return Packet(command, a, b, ByteArray(size).also(from::readFully))
    }

    /** Runs one command, optionally feeding it [data], and returns what it printed. */
    fun run(command: String, data: InputStream? = null, sent: (Long) -> Unit = {}): String {
        val mine = next++
        var theirs = 0
        val said = ByteArrayOutputStream()
        var open = true
        /** Reads until the watch is ready for more, or (with [end]) until the command has finished. */
        fun wait(end: Boolean) {
            while (open) {
                val p = read(input)
                if (p.b != mine) continue
                when (p.command) {
                    OKAY -> { theirs = p.a; if (!end) return }
                    WRTE -> { theirs = p.a; said.write(p.body); write(output, OKAY, mine, theirs, ByteArray(0)) }
                    CLSE -> { open = false; write(output, CLSE, mine, p.a, ByteArray(0)) }
                }
            }
        }
        write(output, OPEN, mine, 0, "exec:$command\u0000".toByteArray())
        wait(false)
        if (theirs == 0) throw IOException("The watch would not run: $command")
        if (data != null) {
            val piece = ByteArray(most)
            var total = 0L
            while (open) {
                val n = data.read(piece)
                if (n < 0) break
                write(output, WRTE, mine, theirs, piece, n)
                wait(false)
                total += n
                sent(total)
            }
            socket.soTimeout = 180_000          // unpacking a big app takes a small watch a while
        }
        wait(true)
        socket.soTimeout = 15_000
        return said.toString("UTF-8").trim()
    }

    fun install(size: Long, apk: InputStream, sent: (Long) -> Unit): String =
        run("cmd package 'install' '-r' -S $size", apk, sent)

    override fun close() = socket.close()

    private companion object {
        const val CNXN = 0x4e584e43
        const val STLS = 0x534c5453
        const val OPEN = 0x4e45504f
        const val OKAY = 0x59414b4f
        const val WRTE = 0x45545257
        const val CLSE = 0x45534c43
        const val VERSION = 0x01000001
        const val STLS_VERSION = 0x01000000
        const val MOST = 1024 * 1024
    }
}
