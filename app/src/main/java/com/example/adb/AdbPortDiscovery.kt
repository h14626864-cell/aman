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

    suspend fun findPairingPort(context: Context, timeoutMs: Long = 6_000): Int? =
        discover(context, PAIRING_SERVICE, timeoutMs)

    suspend fun findConnectPort(context: Context, timeoutMs: Long = 6_000): Int? =
        discover(context, CONNECT_SERVICE, timeoutMs)

    private suspend fun discover(context: Context, serviceType: String, timeoutMs: Long): Int? =
        withTimeoutOrNull(timeoutMs) {
            val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
                ?: return@withTimeoutOrNull null
            suspendCancellableCoroutine { cont ->
                var listener: NsdManager.DiscoveryListener? = null
                var finished = false
                fun finish(port: Int?) {
                    if (finished) return
                    finished = true
                    try {
                        listener?.let { nsd.stopServiceDiscovery(it) }
                    } catch (_: Throwable) {
                    }
                    if (cont.isActive) cont.resume(port)
                }
                listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(serviceType: String) {}
                    override fun onDiscoveryStopped(serviceType: String) {}
                    override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = finish(null)
                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                    override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                        if (serviceInfo.port > 0) finish(serviceInfo.port)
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
