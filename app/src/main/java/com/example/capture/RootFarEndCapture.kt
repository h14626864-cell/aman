package com.example.capture

import android.content.Context
import android.util.Log
import java.io.FilterInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Root path for far-end call audio.
 *
 * Android only lets a privileged (pre-installed) app holding CAPTURE_AUDIO_OUTPUT read the
 * call's downlink, so a user-installed dialer cannot. When the phone is rooted we can do it
 * anyway: `su` starts a second copy of this app's own code through app_process, running as
 * uid 0 (which passes the CAPTURE_AUDIO_OUTPUT check), and that process streams 16 kHz mono
 * PCM16 back over a loopback socket. The caller gets the same [FarEndStream]
 * the Shizuku path returns, so nothing downstream changes.
 *
 * The loopback port is reachable by every app on the phone, so the socket is authenticated:
 * a fresh random token is minted for each capture and handed to the root helper over its
 * stdin (never on the command line, which other processes can read from /proc). The helper
 * must present that token as the first line before any PCM bytes; a connection that does not
 * is closed immediately and the listener keeps waiting for the real recorder.
 */
object RootFarEndCapture {
    private const val TAG = "RootFarEndCapture"
    private const val MAIN_CLASS = "com.example.capture.RootAudioMain"
    private const val ACCEPT_TIMEOUT_MS = 9_000
    private const val AUTH_TIMEOUT_MS = 2_000
    private const val TOKEN_BYTES = 32
    private const val MAX_TOKEN_LINE = 128
    private const val MAX_REJECTED_CONNECTIONS = 8

    @Volatile
    private var availability: Boolean? = null

    /** True when `su` exists and answers as uid 0. Cached after the first check. */
    fun isAvailable(context: Context): Boolean {
        availability?.let { return it }
        val granted = try {
            val process = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            output.contains("uid=0")
        } catch (t: Throwable) {
            Log.w(TAG, "su not available: ${t.javaClass.simpleName}")
            false
        }
        availability = granted
        Log.i(TAG, "root availability = $granted")
        return granted
    }

    /**
     * Opens a far-end stream through a root-spawned recorder, or returns null so the caller
     * can fall back to Shizuku and then to the speakerphone + microphone path.
     */
    suspend fun open(context: Context): FarEndStream? = withContext(Dispatchers.IO) {
        if (!isAvailable(context)) return@withContext null
        var server: ServerSocket? = null
        var process: Process? = null
        try {
            val token = newToken()
            val expected = token.toByteArray(StandardCharsets.US_ASCII)
            val listener = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
            server = listener
            listener.soTimeout = ACCEPT_TIMEOUT_MS
            val port = listener.localPort
            val apkPath = context.applicationInfo.sourceDir
            val command = "CLASSPATH=$apkPath /system/bin/app_process /system/bin $MAIN_CLASS $port"
            val started = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            process = started
            // The token goes over stdin, not argv: /proc/<pid>/cmdline is readable by other
            // processes on many builds, an inherited pipe is not.
            try {
                started.outputStream.write((token + "\n").toByteArray(StandardCharsets.US_ASCII))
                started.outputStream.flush()
            } catch (t: Throwable) {
                Log.w(TAG, "could not hand the token to su: ${t.javaClass.simpleName}")
                try { started.destroy() } catch (_: Throwable) {}
                return@withContext null
            }

            val deadline = System.currentTimeMillis() + ACCEPT_TIMEOUT_MS
            var accepted: Socket? = null
            var rejected = 0
            while (accepted == null) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0 || rejected >= MAX_REJECTED_CONNECTIONS) break
                val candidate = try {
                    listener.soTimeout = remaining.coerceAtMost(ACCEPT_TIMEOUT_MS.toLong()).toInt()
                    listener.accept()
                } catch (t: Throwable) {
                    Log.w(TAG, "root recorder never connected: ${t.javaClass.simpleName}: ${t.message}")
                    null
                } ?: break

                if (authenticate(candidate, expected)) {
                    accepted = candidate
                } else {
                    rejected++
                    Log.w(TAG, "rejected unauthenticated loopback connection ($rejected)")
                    try { candidate.close() } catch (_: Throwable) {}
                }
            }

            val authed = accepted
            if (authed == null) {
                try { started.destroy() } catch (_: Throwable) {}
                return@withContext null
            }

            val rawInput: InputStream = authed.getInputStream()
            val wrapped = object : FilterInputStream(rawInput) {
                override fun close() {
                    try { super.close() } catch (_: Throwable) {}
                    try { authed.close() } catch (_: Throwable) {}
                    try { started.destroy() } catch (_: Throwable) {}
                    try { listener.close() } catch (_: Throwable) {}
                }
            }
            Log.i(TAG, "root far-end capture connected on port $port")
            FarEndStream(wrapped, "ROOT_VOICE_DOWNLINK")
        } catch (t: Throwable) {
            Log.w(TAG, "root far-end capture failed: ${t.javaClass.simpleName}: ${t.message}")
            try { process?.destroy() } catch (_: Throwable) {}
            null
        } finally {
            try { server?.close() } catch (_: Throwable) {}
        }
    }

    /** 32 random bytes as hex. Minted per capture, never reused and never logged. */
    private fun newToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        SecureRandom().nextBytes(bytes)
        val hex = CharArray(bytes.size * 2)
        val digits = "0123456789abcdef"
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            hex[i * 2] = digits[value ushr 4]
            hex[i * 2 + 1] = digits[value and 0x0F]
        }
        return String(hex)
    }

    /**
     * Reads the first line the peer sends and compares it with the minted token in constant
     * time, so a wrong guess leaks nothing about how much of it was right. Anything longer
     * than a token line, anything empty and any read error fails closed.
     */
    private fun authenticate(socket: Socket, expected: ByteArray): Boolean {
        return try {
            socket.soTimeout = AUTH_TIMEOUT_MS
            val input = socket.getInputStream()
            val line = ByteArray(MAX_TOKEN_LINE)
            var length = 0
            var sawNewline = false
            while (length < line.size) {
                val next = input.read()
                if (next == -1) break
                if (next == '\n'.code) { sawNewline = true; break }
                line[length] = next.toByte()
                length++
            }
            if (!sawNewline || length != expected.size) {
                false
            } else {
                val presented = line.copyOfRange(0, length)
                val same = MessageDigest.isEqual(presented, expected)
                java.util.Arrays.fill(presented, 0)
                same
            }
        } catch (t: Throwable) {
            Log.w(TAG, "handshake failed: ${t.javaClass.simpleName}")
            false
        } finally {
            try { socket.soTimeout = 0 } catch (_: Throwable) {}
        }
    }
}
