package com.glasshome.launcher.clean

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey

/**
 * Talks to this TV's own debugging service (adbd on the network port), the same way the
 * laptop toolkit does. On this TV only a debugging session may close other apps or clear
 * their cache, so this is how Clean up works. The TV asks once ("Allow USB debugging?")
 * before it trusts Glass Home's key; nothing works until the user says OK on screen.
 *
 * Only [AdbCommands] are ever run through it.
 */
internal class LocalAdb private constructor(
    private val key: AdbKey,
    private val socket: Socket,
) : Closeable {

    private val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
    private val output: OutputStream = socket.getOutputStream()
    private var nextLocalId = 1
    private var connected = false

    /** True if the TV already trusts this key; false if it must be approved on screen. */
    fun handshake(): Boolean {
        send(A_CNXN, A_VERSION, MAX_PAYLOAD, "host::\u0000".toByteArray(Charsets.US_ASCII))
        var signed = false
        while (true) {
            val m = read()
            when {
                m.command == A_CNXN -> {
                    connected = true
                    return true
                }
                m.command == A_AUTH && m.arg0 == AUTH_TOKEN -> {
                    if (signed) return false // signature refused: key not trusted yet
                    signed = true
                    send(A_AUTH, AUTH_SIGNATURE, 0, key.sign(m.data))
                }
                m.command == A_STLS -> throw IOException("The TV wants a paired (TLS) connection")
                else -> throw IOException("Unexpected reply from the TV")
            }
        }
    }

    /**
     * Offers the public key: the TV shows its "Allow USB debugging?" prompt. Returns true once
     * the user allows it; false on timeout or when [giveUp] says the prompt was dismissed
     * (Cancel doesn't close the connection, so that has to be detected from the app side).
     */
    fun requestApproval(timeoutMs: Long, giveUp: () -> Boolean): Boolean {
        send(A_AUTH, AUTH_RSAPUBLICKEY, 0, key.publicKeyPayload)
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        try {
            while (true) {
                // Poll instead of a read timeout, so a timeout never splits a message.
                while (input.available() == 0) {
                    if (SystemClock.elapsedRealtime() >= deadline || giveUp()) return false
                    Thread.sleep(200)
                }
                socket.soTimeout = 5_000
                if (read().command == A_CNXN) {
                    connected = true
                    return true
                }
            }
        } catch (e: IOException) {
            return false // connection dropped
        } catch (e: InterruptedException) {
            return false
        }
    }

    /** Runs a shell command and returns what it printed. */
    fun shell(command: String, timeoutMs: Int = 120_000): String {
        if (!connected) throw IOException("Not connected")
        socket.soTimeout = timeoutMs
        val local = nextLocalId++
        send(A_OPEN, local, 0, "shell:$command\u0000".toByteArray(Charsets.UTF_8))
        val out = ByteArrayOutputStream()
        var remote = 0
        while (true) {
            val m = read()
            if (m.arg1 != local) continue // another stream
            when (m.command) {
                A_OKAY -> remote = m.arg0
                A_WRTE -> {
                    out.write(m.data)
                    send(A_OKAY, local, m.arg0, EMPTY)
                }
                A_CLSE -> {
                    if (remote != 0) send(A_CLSE, local, remote, EMPTY)
                    return out.toString("UTF-8")
                }
            }
        }
    }

    override fun close() {
        connected = false
        try {
            socket.close()
        } catch (e: IOException) {
            // already closed
        }
    }

    // ---- Transport --------------------------------------------------------------------

    private class Message(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    private fun read(): Message {
        val header = ByteArray(24)
        input.readFully(header)
        val b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = b.int
        val arg0 = b.int
        val arg1 = b.int
        val length = b.int
        if (length < 0 || length > 16 * 1024 * 1024) throw IOException("Corrupt message")
        val data = ByteArray(length)
        input.readFully(data)
        return Message(command, arg0, arg1, data)
    }

    private fun send(command: Int, arg0: Int, arg1: Int, data: ByteArray) {
        var check = 0
        for (byte in data) check += byte.toInt() and 0xFF
        val packet = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        packet.putInt(command).putInt(arg0).putInt(arg1).putInt(data.size).putInt(check).putInt(command.inv())
        packet.put(data)
        output.write(packet.array())
        output.flush()
    }

    companion object {
        private const val A_CNXN = 0x4e584e43
        private const val A_AUTH = 0x48545541
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_CLSE = 0x45534c43
        private const val A_WRTE = 0x45545257
        private const val A_STLS = 0x534c5453
        private const val A_VERSION = 0x01000001
        private const val MAX_PAYLOAD = 256 * 1024
        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_RSAPUBLICKEY = 3
        private val EMPTY = ByteArray(0)

        /** The TV's network debugging port (it listens on every address, loopback included). */
        private const val PORT = 5555

        fun open(context: Context, timeoutMs: Int = 4_000): LocalAdb {
            val key = AdbKey.load(context)
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress("127.0.0.1", PORT), timeoutMs)
                socket.tcpNoDelay = true
                socket.soTimeout = timeoutMs
            } catch (e: IOException) {
                socket.close()
                throw e
            }
            return LocalAdb(key, socket)
        }
    }
}

/** The fixed commands Glass Home runs through [LocalAdb]. Nothing else is ever sent. */
internal object AdbCommands {
    /** Closes idle (cached) apps only: nothing on screen, playing, or running a service. */
    const val CLOSE_IDLE_APPS = "am kill-all"

    /** Asks Android to delete every app's cache files (apps rebuild what they need). */
    const val TRIM_CACHES = "pm trim-caches 999G"
}

/**
 * Glass Home's own debugging key (RSA 2048), created on first use and kept in the app's
 * private storage. Signs adbd's login challenge and provides the public key in the format
 * adbd stores (struct RSAPublicKey from libcrypto_utils).
 */
internal class AdbKey private constructor(
    private val modulus: BigInteger,
    private val privateExponent: BigInteger,
    publicExponent: BigInteger,
) {
    val publicKeyPayload: ByteArray =
        (encodePublicKey(modulus, publicExponent) + " glasshome@tv\u0000").toByteArray(Charsets.US_ASCII)

    /** PKCS#1 v1.5 signature of the 20-byte token, treated as a SHA-1 digest (as adbd expects). */
    fun sign(token: ByteArray): ByteArray {
        val k = (modulus.bitLength() + 7) / 8
        val t = SHA1_DIGEST_INFO + token
        if (t.size + 11 > k) throw IOException("Token too long")
        val em = ByteArray(k)
        em[1] = 1
        for (i in 2 until k - t.size - 1) em[i] = 0xFF.toByte()
        System.arraycopy(t, 0, em, k - t.size, t.size)
        val s = BigInteger(1, em).modPow(privateExponent, modulus)
        return bigEndian(s, k)
    }

    companion object {
        private val SHA1_DIGEST_INFO = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        )

        @Volatile
        private var cached: AdbKey? = null

        @Synchronized
        fun load(context: Context): AdbKey {
            cached?.let { return it }
            val dir = File(context.filesDir, "adb").apply { mkdirs() }
            val file = File(dir, "adbkey")
            val parts = if (file.exists()) file.readText().trim().split('\n') else emptyList()
            val key = if (parts.size == 3) {
                AdbKey(BigInteger(parts[0], 16), BigInteger(parts[1], 16), BigInteger(parts[2], 16))
            } else {
                val generator = KeyPairGenerator.getInstance("RSA")
                generator.initialize(2048)
                val pair = generator.generateKeyPair()
                val pub = pair.public as RSAPublicKey
                val priv = pair.private as RSAPrivateKey
                val tmp = File(dir, "adbkey.tmp")
                tmp.writeText("${pub.modulus.toString(16)}\n${priv.privateExponent.toString(16)}\n${pub.publicExponent.toString(16)}\n")
                if (!tmp.renameTo(file)) throw IOException("Could not save the key")
                AdbKey(pub.modulus, priv.privateExponent, pub.publicExponent)
            }
            cached = key
            return key
        }

        private fun encodePublicKey(n: BigInteger, e: BigInteger): String {
            val size = (n.bitLength() + 7) / 8 // 256 for a 2048-bit key
            val r32 = BigInteger.ONE.shiftLeft(32)
            val n0inv = r32.subtract(n.mod(r32).modInverse(r32)).mod(r32).toLong().toInt()
            val rr = BigInteger.ONE.shiftLeft(size * 8 * 2).mod(n)
            val buf = ByteBuffer.allocate(4 + 4 + size + size + 4).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(size / 4) // modulus length in 32-bit words
            buf.putInt(n0inv)
            buf.put(littleEndian(n, size))
            buf.put(littleEndian(rr, size))
            buf.putInt(e.toInt())
            return Base64.encodeToString(buf.array(), Base64.NO_WRAP)
        }

        private fun littleEndian(value: BigInteger, size: Int): ByteArray {
            val be = value.toByteArray()
            val out = ByteArray(size)
            for (i in 0 until minOf(size, be.size)) out[i] = be[be.size - 1 - i]
            return out
        }

        private fun bigEndian(value: BigInteger, size: Int): ByteArray {
            val raw = value.toByteArray()
            val out = ByteArray(size)
            val copy = minOf(raw.size, size)
            System.arraycopy(raw, raw.size - copy, out, size - copy, copy)
            return out
        }
    }
}
