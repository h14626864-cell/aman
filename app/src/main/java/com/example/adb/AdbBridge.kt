package com.example.adb

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.adb.FileKeyProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    val endpoint: String = "",
    /**
     * True only when a real shell round-trip just succeeded. The stored flag alone is not
     * proof: Wireless debugging restarts with a new connect port whenever Wi-Fi or the
     * network changes, so a saved port goes stale while the pairing itself stays valid.
     */
    val reachable: Boolean = false
)

/** Wi-Fi or Ethernet is up, which is what Wireless debugging (and its adbd) needs. */
fun hasLanNetwork(context: Context): Boolean = try {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val network = cm?.activeNetwork
    val caps = network?.let { cm.getNetworkCapabilities(it) }
    caps != null && (
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        )
} catch (_: Throwable) {
    false
}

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
 *
 * Pairing and connection are two different things. adbd picks a new random connect port
 * every time it starts (toggling Wi-Fi, turning the network on, a reboot), so the saved
 * port is refreshed from the device itself before anything is reported as broken.
 */
object AdbBridge {
    private const val HOST = "127.0.0.1"
    private const val PAIR_TIMEOUT_MS = 25_000L
    private const val SHELL_TIMEOUT_MS = 12_000L
    private const val PROBE_TIMEOUT_MS = 7_000L
    private const val DISCOVERY_TIMEOUT_MS = 4_000L
    private const val PREFS = "aman_adb"
    private const val KEY_PAIRED = "paired"
    private const val KEY_CONNECT_PORT = "connect_port"
    private const val KEY_HOST = "host"
    private const val KEY_PENDING_HOST = "pending_host"
    private const val KEY_PENDING_PAIR_PORT = "pending_pair_port"
    private const val KEY_PENDING_CONNECT_PORT = "pending_connect_port"
    private const val PROBE_COMMAND = "echo aman-ok"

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
            detail = if (paired && connectPort <= 0) {
                "الإقران محفوظ بس منفذ الاتصال لسه مش معروف — بيدوّر عليه تلقائياً"
            } else {
                ""
            },
            connectPort = connectPort,
            // Nothing has been verified yet in this process.
            reachable = false
        )
    }

    fun forget(context: Context) {
        prefs(context).edit().clear().apply()
        try { keyFile(context).delete() } catch (_: Throwable) {}
        try { File(keyFile(context).parentFile, "adbkey.pub").delete() } catch (_: Throwable) {}
        _status.value = AdbStatus()
    }

    /** One shell round-trip against an explicit endpoint, with its own timeout. */
    private suspend fun shellOnce(
        context: Context,
        host: String,
        port: Int,
        command: String
    ): Result<String> =
        withContext(Dispatchers.IO) {
            if (port <= 0) return@withContext Result.failure(IllegalStateException("منفذ غير صالح"))
            try {
                withTimeoutOrNull(SHELL_TIMEOUT_MS) {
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
                } ?: Result.failure(IllegalStateException("انتهت مهلة الاتصال على المنفذ $port"))
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    private suspend fun probe(context: Context, host: String, port: Int): Boolean =
        port > 0 && shellOnce(context, host, port, PROBE_COMMAND).getOrNull()?.contains("aman-ok") == true

    /**
     * The connect port as the device currently has it. adbd's port changes on every restart,
     * so the stored value is the last resort, not the first answer.
     */
    private suspend fun resolveConnectPort(context: Context, allowDiscovery: Boolean): Int {
        if (allowDiscovery) {
            AdbPortDiscovery.findConnectService(context, DISCOVERY_TIMEOUT_MS)
                ?.port?.takeIf { it > 0 }?.let { return it }
        }
        systemConnectPort(context).takeIf { it > 0 }?.let { return it }
        return prefs(context).getInt(KEY_CONNECT_PORT, 0)
    }

    /**
     * Best-effort: turns Wireless debugging back on with the WRITE_SECURE_SETTINGS grant the
     * user gave from the pairing screen. Without it, a Wi-Fi toggle leaves adbd off and the
     * direct audio route is impossible until the user opens developer options again.
     */
    private suspend fun tryReEnableWirelessDebugging(context: Context): Boolean = try {
        val resolver = context.contentResolver
        val wifiOn = Settings.Global.getInt(resolver, "adb_wifi_enabled", 0) == 1
        if (wifiOn) {
            false
        } else {
            Settings.Global.putInt(resolver, "adb_enabled", 1)
            Settings.Global.putInt(resolver, "adb_wifi_enabled", 1)
            delay(2_500)
            true
        }
    } catch (_: SecurityException) {
        false
    } catch (_: Throwable) {
        false
    }

    /**
     * Makes the link usable right now and reports the truth: probes the stored port, then
     * the port the device publishes, re-enabling Wireless debugging when the grant allows.
     */
    suspend fun ensureConnected(context: Context): AdbStatus = withContext(Dispatchers.IO) {
        val p = prefs(context)
        val paired = p.getBoolean(KEY_PAIRED, false)
        if (!paired) {
            val status = AdbStatus(AdbLinkState.NOT_PAIRED, "الجهاز مش مقرون")
            _status.value = status
            return@withContext status
        }
        val host = p.getString(KEY_HOST, HOST) ?: HOST
        val stored = p.getInt(KEY_CONNECT_PORT, 0)
        if (stored > 0 && probe(context, host, stored)) {
            val status = AdbStatus(
                AdbLinkState.PAIRED, "مقرون — الاتصال شغّال ✓", stored, 0, "$host:$stored", true
            )
            _status.value = status
            return@withContext status
        }
        val lan = hasLanNetwork(context)
        var resolved = resolveConnectPort(context, allowDiscovery = lan)
        if (resolved <= 0 || !probe(context, host, resolved)) {
            if (lan && tryReEnableWirelessDebugging(context)) {
                resolved = resolveConnectPort(context, allowDiscovery = true)
            }
            if (resolved > 0 && !probe(context, host, resolved)) {
                resolved = 0
            }
        }
        val status = if (resolved > 0) {
            p.edit().putInt(KEY_CONNECT_PORT, resolved).putString(KEY_HOST, host).apply()
            recordError(context, "connect port refreshed to $resolved")
            AdbStatus(
                AdbLinkState.PAIRED, "مقرون — الاتصال شغّال ✓ (المنفذ اتجدد: $resolved)",
                resolved, 0, "$host:$resolved", true
            )
        } else {
            AdbStatus(
                AdbLinkState.PAIRED,
                if (lan) {
                    "مقرون، بس الاتصال واقف دلوقتي. افتح «تصحيح الأخطاء اللاسلكي» في الإعدادات واقفلها وافتحها، واضغط «حدّث الاتصال»."
                } else {
                    "مقرون، بس مفيش واي فاي فالتصحيح اللاسلكي مقفول. شغّل الواي فاي واضغط «حدّث الاتصال»."
                },
                stored, 0, "", false
            )
        }
        _status.value = status
        status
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
        if (result.isFailure) {
            val error = result.exceptionOrNull()
            val why = buildString {
                error?.javaClass?.simpleName?.let { append(it).append(": ") }
                append(error?.message?.takeIf { it.isNotBlank() } ?: "فشل الإقران")
            }
            recordError(context, "pair pairingPort=$pairingPortFinal connectPort=$connectPort -> $why")
            val status = AdbStatus(
                AdbLinkState.ERROR, why, connectPort, pairingPortFinal, "$target:$pairingPortFinal"
            )
            _status.value = status
            return@withContext status
        }
        // Paired. adbd restarts right after pairing, so the connect port is read again a few
        // times instead of trusting whatever the screen showed a moment ago.
        prefs(context).edit()
            .putBoolean(KEY_PAIRED, true)
            .putString(KEY_HOST, target)
            .apply()
        var resolvedConnect = connectPort.takeIf { it > 0 } ?: 0
        var connected = resolvedConnect > 0 && probe(context, target, resolvedConnect)
        var attempt = 0
        while (!connected && attempt < 5) {
            if (attempt > 0) delay(900)
            val found = resolveConnectPort(context, allowDiscovery = true)
            if (found > 0) {
                resolvedConnect = found
                connected = probe(context, target, found)
            }
            attempt++
        }
        if (resolvedConnect > 0) {
            prefs(context).edit().putInt(KEY_CONNECT_PORT, resolvedConnect).apply()
        }
        val detail = if (connected) {
            "تم الإقران والاتصال ✓"
        } else {
            "تم الإقران، بس الاتصال لسه واقف — شغّل الواي فاي واضغط «حدّث الاتصال» هنا، والأمان هيلقط لوحده."
        }
        if (!connected) {
            recordError(context, "paired but no shell on connectPort=$resolvedConnect")
        }
        val status = AdbStatus(
            AdbLinkState.PAIRED, detail, resolvedConnect, pairingPortFinal,
            "$target:$pairingPortFinal", connected
        )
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

    /**
     * Runs one shell command on the paired device. Returns stdout or the failure reason.
     *
     * The saved connect port is tried first; if that fails the port is looked up on the
     * device and the command is retried once, because adbd's port changes with every
     * network change while the pairing stays valid.
     */
    suspend fun shell(context: Context, command: String): Result<String> =
        withContext(Dispatchers.IO) {
            val p = prefs(context)
            val host = p.getString(KEY_HOST, HOST) ?: HOST
            var port = p.getInt(KEY_CONNECT_PORT, 0)
            var firstFailure: Result<String>? = null
            if (port > 0) {
                val first = shellOnce(context, host, port, command)
                if (first.isSuccess) return@withContext first
                firstFailure = first
            }
            if (!p.getBoolean(KEY_PAIRED, false) && port <= 0) {
                return@withContext Result.failure(IllegalStateException("الجهاز مش مقرون"))
            }
            val refreshed = resolveConnectPort(context, allowDiscovery = hasLanNetwork(context))
            if (refreshed > 0 && refreshed != port) {
                val retry = shellOnce(context, host, refreshed, command)
                if (retry.isSuccess) {
                    p.edit().putInt(KEY_CONNECT_PORT, refreshed).putString(KEY_HOST, host).apply()
                    return@withContext retry
                }
                firstFailure = retry
            }
            val reason = firstFailure?.exceptionOrNull()?.message.orEmpty()
            Result.failure(
                IllegalStateException(
                    if (reason.isBlank()) "الجهاز مش مقرون"
                    else "الاتصال بالإقران واقف ($reason) — اضغط «حدّث الاتصال» في شاشة الإقران"
                )
            )
        }

    /**
     * The one-time grant that lets Aman turn Wireless debugging back on itself after a
     * reboot, so pairing is not repeated. Shell can grant it; an ordinary app cannot.
     */
    suspend fun grantSecureSettings(context: Context): Result<String> =
        shell(context, "pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS")
}
