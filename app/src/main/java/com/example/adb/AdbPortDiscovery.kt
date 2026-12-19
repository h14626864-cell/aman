package com.example.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds the ports Wireless debugging is listening on, so the user never types them.
 *
 * adbd advertises two mDNS services on the phone itself: `_adb-tls-pairing._tcp` while the
 * "Pair device with pairing code" dialog is open, and `_adb-tls-connect._tcp` for the
 * connection port. Both are on 127.0.0.1, so discovery works with Wi-Fi on and no network
 * traffic leaves the device.
 */
object AdbPortDiscovery {
    private const val PAIRING_SERVICE = "_adb-tls-pairing._tcp"
    private const val CONNECT_SERVICE = "_adb-tls-connect._tcp"

    data class AdbService(val host: String?, val port: Int)

    suspend fun findPairingService(context: Context, timeoutMs: Long = 6_000): AdbService? =
        discover(context, PAIRING_SERVICE, timeoutMs)

    suspend fun findConnectService(context: Context, timeoutMs: Long = 6_000): AdbService? =
        discover(context, CONNECT_SERVICE, timeoutMs)

    suspend fun findPairingPort(context: Context, timeoutMs: Long = 6_000): Int? =
        findPairingService(context, timeoutMs)?.port

    suspend fun findConnectPort(context: Context, timeoutMs: Long = 6_000): Int? =
        findConnectService(context, timeoutMs)?.port

    private suspend fun discover(context: Context, serviceType: String, timeoutMs: Long): AdbService? =
        withTimeoutOrNull(timeoutMs) {
            val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
                ?: return@withTimeoutOrNull null
            suspendCancellableCoroutine<AdbService?> { cont ->
                var listener: NsdManager.DiscoveryListener? = null
                var finished = false
                fun finish(service: AdbService?) {
                    if (finished) return
                    finished = true
                    try {
                        listener?.let { nsd.stopServiceDiscovery(it) }
                    } catch (_: Throwable) {
                    }
                    if (cont.isActive) cont.resume(service)
                }
                listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(serviceType: String) {}
                    override fun onDiscoveryStopped(serviceType: String) {}
                    override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = finish(null)
                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                    override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                        // NsdServiceInfo from discovery carries no port; it only arrives after
                        // resolveService, which is why reading .port here always found nothing.
                        if (serviceInfo.port > 0) {
                            finish(AdbService(serviceInfo.host?.hostAddress, serviceInfo.port))
                            return
                        }
                        try {
                            nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                                override fun onServiceResolved(info: NsdServiceInfo) {
                                    if (info.port > 0) {
                                        finish(AdbService(info.host?.hostAddress, info.port))
                                    }
                                }
                            })
                        } catch (_: Throwable) {
                        }
                    }
                }
                try {
                    nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                } catch (_: Throwable) {
                    finish(null)
                }
                cont.invokeOnCancellation {
                    try {
                        listener?.let { nsd.stopServiceDiscovery(it) }
                    } catch (_: Throwable) {
                    }
                }
            }
        }
}
