package com.example.adb

import android.content.Context
import android.provider.Settings
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.adb.FileKeyProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class AdbLinkState { NOT_PAIRED, PAIRED, ERROR }

data class AdbStatus(
    val state: AdbLinkState = AdbLinkState.NOT_PAIRED,
    val detail: String = "",
    val connectPort: Int = 0,
    val pairingPort: Int = 0,
    /** The exact endpoint the last attempt used, kept for the copyable log line. */
    val endpoint: String = ""
)

/**
 * Aman's own ADB connection to the phone it runs on.
 *
 * The phone is both ends: the app pairs over 127.0.0.1 with the phone's own Wireless
 * debugging (the same SPAKE2 exchange a laptop does, with the six-digit code), then uses
 * that shell session to grant itself WRITE_SECURE_SETTINGS and to start the privileged
 * audio helper with app_process. Nothing leaves the device and no helper app is involved.
 *
 * The ADB private key lives in app-private storage (filesDir/adb/adbkey), which Android
 * sandboxes to this uid; it is generated once and reused, so pairing is a one-time step.
 */
object AdbBridge {
    private const val HOST = "127.0.0.1"
    private const val PAIR_TIMEOUT_MS = 25_000L
    private const val PREFS = "aman_adb"
    private const val KEY_PAIRED = "paired"
    private const val KEY_CONNECT_PORT = "connect_port"
    private const val KEY_HOST = "host"
    private const val KEY_PENDING_HOST = "pending_host"
    private const val KEY_PENDING_PAIR_PORT = "pending_pair_port"
    private const val KEY_PENDING_CONNECT_PORT = "pending_connect_port"

    private val _status = MutableStateFlow(AdbStatus())
    val status: StateFlow<AdbStatus> = _status

    fun lastErrorFile(context: Context): File = File(File(context.filesDir, "adb"), "last-error.txt")

    private fun recordError(context: Context, text: String) {
        try {
            lastErrorFile(context).writeText("${System.currentTimeMillis()} $text\n", Charsets.UTF_8)
        } catch (_: Throwable) {
        }
    }

    fun readLastError(context: Context): String =
        try { lastErrorFile(context).readText(Charsets.UTF_8).trim() } catch (_: Throwable) { "" }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keyFile(context: Context): File =
        File(File(context.filesDir, "adb"), "adbkey").apply { parentFile?.mkdirs() }

    /**
     * Wireless debugging publishes its listening port in Settings.Global on most builds.
     * Reading it is a plain read of a world-readable key; if the key is absent or protected
     * this returns -1 and discovery or the user's own value takes over.
     */
    private fun systemConnectPort(context: Context): Int = try {
        Settings.Global.getInt(context.contentResolver, "adb_wifi_port", -1)
    } catch (_: Throwable) {
        -1
    }

    private fun keyProvider(context: Context) =
        FileKeyProvider(keyFile(context), identityComment = "aman@android")

    /** Reads the stored pairing state; safe to call on every screen open. */
    fun load(context: Context) {
        val p = prefs(context)
        val connectPort = p.getInt(KEY_CONNECT_PORT, 0)
        val storedPairing = p.getInt(KEY_PENDING_PAIR_PORT, 0)
        if (storedPairing > 0 && storedPairing == connectPort) {
            p.edit().remove(KEY_PENDING_PAIR_PORT).apply()
        }
        val paired = p.getBoolean(KEY_PAIRED, false)
        _status.value = AdbStatus(
            state = if (paired) AdbLinkState.PAIRED else AdbLinkState.NOT_PAIRED,
            connectPort = connectPort
        )
    }

    fun forget(context: Context) {
        prefs(context).edit().clear().apply()
        try { keyFile(context).delete() } catch (_: Throwable) {}
        try { File(keyFile(context).parentFile, "adbkey.pub").delete() } catch (_: Throwable) {}
        _status.value = AdbStatus()
    }

    /**
     * Pairs with the phone's Wireless debugging using the six-digit code it shows.
     * [connectPort] is the port shown above the code (the "IP address & Port" line),
     * [pairingPort] is the port on the "Pair device with pairing code" dialog.
     */
    suspend fun pair(
        context: Context,
        host: String,
        pairingPort: Int,
        connectPort: Int,
        code: String
    ): AdbStatus = withContext(Dispatchers.IO) {
        val trimmed = code.trim()
        if (trimmed.length != 6 || trimmed.any { !it.isDigit() }) {
            return@withContext AdbStatus(
                AdbLinkState.ERROR,
                "اكتب كود الإقران (6 أرقام) اللي في شاشة التصحيح اللاسلكي",
                connectPort,
                pairingPort
            )
        }
        // Ports are found on the device (mDNS) unless the user typed them by hand.
        // Discovery first: while the pairing dialog is open adbd advertises
        // _adb-tls-pairing._tcp with the port the code belongs to. A stored or typed port is
        // only a fallback, because the port shown on the main Wireless debugging screen is the
        // *connect* port and pairing against it fails with a TLS handshake error.
        val discoveredPairing = AdbPortDiscovery.findPairingService(context)
        val manualPairingPort = pairingPort.takeIf { it > 0 && it != connectPort }
        val target = (discoveredPairing?.host?.takeIf { it.isNotBlank() } ?: host.trim().ifBlank { HOST })
        val resolvedPairingPort = discoveredPairing?.port ?: manualPairingPort
        if (resolvedPairingPort == null || resolvedPairingPort <= 0) {
            return@withContext AdbStatus(
                AdbLinkState.ERROR,
                "مش لاقي منفذ الإقران — اكتب الرقم اللي بعد النقطتين جنب رمز الإقران في نفس البوب-أب",
                connectPort,
                pairingPort
            )
        }
        val resolvedConnectPort = when {
            connectPort > 0 -> connectPort
            else -> AdbPortDiscovery.findConnectService(context)?.port
                ?: systemConnectPort(context).takeIf { it > 0 }
                ?: prefs(context).getInt(KEY_CONNECT_PORT, 0)
        }
        val pairingPortFinal = resolvedPairingPort
        val result = try {
            withTimeoutOrNull(PAIR_TIMEOUT_MS) {
                AdbClient.pairTls(target, pairingPortFinal, trimmed, keyProvider(context))
            } ?: Result.failure<Any>(
                IllegalStateException("انتهت المهلة (${PAIR_TIMEOUT_MS / 1000} ثانية) قبل ما الإقران يكتمل — اتأكد إن بوب-أب الإقران لسه مفتوح")
            )
        } catch (t: Throwable) {
            Result.failure<Any>(t)
        }
        val status = if (result.isSuccess) {
            prefs(context).edit()
                .putBoolean(KEY_PAIRED, true)
                .putInt(KEY_CONNECT_PORT, resolvedConnectPort)
                .putString(KEY_HOST, target)
                .apply()
            val ping = shell(context, "echo aman-ok")
            val detail = if (ping.isSuccess && ping.getOrNull()?.contains("aman-ok") == true) {
                "تم الإقران والاتصال ✓"
            } else {
                val whyPing = ping.exceptionOrNull()?.message ?: "بدون رد"
                recordError(context, "paired but shell failed on port $resolvedConnectPort: $whyPing")
                "تم الإقران، بس مش قادر أفتح جلسة على منفذ الاتصال ($resolvedConnectPort). افتح شاشة «تصحيح الأخطاء اللاسلكي» الرئيسية واكتب المنفذ اللي فيها في «متقدم»."
            }
            AdbStatus(AdbLinkState.PAIRED, detail, resolvedConnectPort, pairingPortFinal, "$target:$pairingPortFinal")
        } else {
            val error = result.exceptionOrNull()
            val why = buildString {
                error?.javaClass?.simpleName?.let { append(it).append(": ") }
                append(error?.message?.takeIf { it.isNotBlank() } ?: "فشل الإقران")
            }
            recordError(context, "pair pairingPort=$pairingPortFinal connectPort=$resolvedConnectPort -> $why")
            AdbStatus(AdbLinkState.ERROR, why, resolvedConnectPort, pairingPortFinal, "$target:$pairingPortFinal")
        }
        _status.value = status
        status
    }

    /** Stores what the notification needs so the typed code can pair without the UI. */
    fun rememberPending(context: Context, host: String, pairingPort: Int, connectPort: Int) {
        prefs(context).edit()
            .putString(KEY_PENDING_HOST, host)
            .putInt(KEY_PENDING_PAIR_PORT, pairingPort)
            .putInt(KEY_PENDING_CONNECT_PORT, connectPort)
            .apply()
    }

    /** Pairs using the host and ports stored by [rememberPending] plus the typed code. */
    suspend fun pairPending(context: Context, code: String): AdbStatus {
        val p = prefs(context)
        return pair(
            context = context,
            host = p.getString(KEY_PENDING_HOST, HOST) ?: HOST,
            pairingPort = p.getInt(KEY_PENDING_PAIR_PORT, 0),
            connectPort = p.getInt(KEY_PENDING_CONNECT_PORT, 0),
            code = code
        )
    }

    /** Runs one shell command on the paired device. Returns stdout or the failure reason. */
    suspend fun shell(context: Context, command: String): Result<String> =
        withContext(Dispatchers.IO) {
            val port = prefs(context).getInt(KEY_CONNECT_PORT, 0)
            val host = prefs(context).getString(KEY_HOST, HOST) ?: HOST
            if (port <= 0) return@withContext Result.failure(IllegalStateException("الجهاز مش مقرون"))
            try {
                AdbClient.connectTls(host, port, keyProvider(context)).use { client ->
                    val result = client.shell(command)
                    if (result.isSuccess) {
                        Result.success(result.stdoutText)
                    } else {
                        Result.failure(
                            IllegalStateException(
                                result.stderrText.ifBlank { "exit ${result.exitCode}" }
                            )
                        )
                    }
                }
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    /**
     * The one-time grant that lets Aman turn Wireless debugging back on itself after a
     * reboot, so pairing is not repeated. Shell can grant it; an ordinary app cannot.
     */
    suspend fun grantSecureSettings(context: Context): Result<String> =
        shell(context, "pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS")
}
