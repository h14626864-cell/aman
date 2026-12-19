package com.example.capture

import java.io.InputStream

/**
 * Live far-end (the other party's) call audio, 16 kHz mono PCM16, already privileged and
 * opened by whichever route worked. Nothing downstream cares whether it came from a root
 * helper or from a shell-uid helper started over the app's own ADB connection.
 */
class FarEndStream(
    val input: InputStream,
    val label: String,
    private val onClose: () -> Unit = {}
) {
    fun close() {
        try { input.close() } catch (_: Throwable) {}
        try { onClose() } catch (_: Throwable) {}
    }
}
