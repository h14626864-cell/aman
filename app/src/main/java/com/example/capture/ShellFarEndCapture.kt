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
import com.example.adb.AdbBridge

/**
 * Far-end call audio through Aman's own ADB session — no root, no helper app.
 *
 * The ADB shell runs the helper as the shell uid, which may hold the call-capture
 * permissions; the helper streams 16 kHz mono PCM16 back over loopback. The same token
 * handshake as the root route protects that port, so another app on the phone cannot
 * subscribe to the call by finding the port.
 */
object ShellFarEndCapture {
    private const val TAG = "ShellFarEndCapture"
    private const val MAIN_CLASS = "com.example.capture.ShellAudioMain"
    private const val ACCEPT_TIMEOUT_MS = 12_000
    private const val AUTH_TIMEOUT_MS = 2_000
    private const val TOKEN_BYTES = 32
    private const val MAX_TOKEN_LINE = 128
    private const val MAX_REJECTED_CONNECTIONS = 8

    suspend fun open(context: Context): FarEndStream? = withContext(Dispatchers.IO) {
        var server: ServerSocket? = null
        try {
            val token = newToken()
            val expected = token.toByteArray(StandardCharsets.US_ASCII)
            val listener = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
            server = listener
            val port = listener.localPort
            val apkPath = context.applicationInfo.sourceDir
            // nohup + redirect so the helper outlives the short ADB session.
            val command = "AMAN_TOKEN=$token CLASSPATH=$apkPath nohup /system/bin/app_process " +
                "/system/bin $MAIN_CLASS $port >/dev/null 2>&1 &"
            val launched = AdbBridge.shell(context, command)
            if (launched.isFailure) {
                Log.w(TAG, "could not start the shell helper: ${launched.exceptionOrNull()?.message}")
                return@withContext null
            }
            listener.soTimeout = ACCEPT_TIMEOUT_MS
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
                    Log.w(TAG, "shell helper never connected: ${t.javaClass.simpleName}")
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
            val authed = accepted ?: return@withContext null
            val rawInput: InputStream = authed.getInputStream()
            val wrapped = object : FilterInputStream(rawInput) {
                override fun close() {
                    try { super.close() } catch (_: Throwable) {}
                    try { authed.close() } catch (_: Throwable) {}
                    try { listener.close() } catch (_: Throwable) {}
                }
            }
            Log.i(TAG, "shell far-end capture connected on port $port")
            FarEndStream(wrapped, "SHELL_VOICE_DOWNLINK")
        } catch (t: Throwable) {
            Log.w(TAG, "shell far-end capture failed: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            try { server?.close() } catch (_: Throwable) {}
        }
    }

    private fun newToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        SecureRandom().nextBytes(bytes)
        val digits = "0123456789abcdef"
        val hex = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            hex[i * 2] = digits[value ushr 4]
            hex[i * 2 + 1] = digits[value and 0x0F]
        }
        return String(hex)
    }

    private fun authenticate(socket: Socket, expected: ByteArray): Boolean = try {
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
    } catch (_: Throwable) {
        false
    } finally {
        try { socket.soTimeout = 0 } catch (_: Throwable) {}
    }
}
