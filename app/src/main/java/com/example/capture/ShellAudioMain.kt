package com.example.capture

import android.media.AudioFormat
import android.media.AudioRecord
import java.net.Socket
import java.nio.charset.StandardCharsets
import kotlin.system.exitProcess

/**
 * The privileged audio helper for the in-app ADB route.
 *
 * Started by [ShellFarEndCapture] over Aman's own ADB session as:
 *   AMAN_TOKEN=<token> CLASSPATH=<app.apk> app_process /system/bin com.example.capture.ShellAudioMain <port>
 *
 * It runs as the shell uid, which is the uid that holds CAPTURE_AUDIO_OUTPUT and
 * CAPTURE_VOICE_COMMUNICATION_OUTPUT — the two permissions no ordinary app can have.
 * [ShellEnv] gives the process a Context that presents itself as com.android.shell, the
 * same trick scrcpy uses, so AudioRecord accepts the call-audio source.
 *
 * The token arrives in the environment (not argv, which /proc exposes) and is echoed back
 * as the first line of the loopback socket before any PCM, so the app knows this recorder
 * is the one it started.
 */
object ShellAudioMain {

    private const val SAMPLE_RATE = 16000
    private const val SOURCE_VOICE_DOWNLINK = 3
    private const val SOURCE_VOICE_CALL = 4

    @JvmStatic
    fun main(args: Array<String>) {
        val port = args.getOrNull(0)?.toIntOrNull() ?: exitProcess(2)
        val token = System.getenv("AMAN_TOKEN")?.takeIf { it.length in 32..128 } ?: exitProcess(4)
        var socket: Socket? = null
        var recorder: AudioRecord? = null
        try {
            try {
                ShellEnv.ensureReady()
            } catch (_: Throwable) {
                // Without the shell context AudioRecord will still be attempted; the app
                // sees no audio and reports it instead of pretending to listen.
            }
            socket = Socket("127.0.0.1", port)
            val output = socket.getOutputStream()
            output.write((token + "\n").toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            val rec = openRecorder() ?: exitProcess(3)
            recorder = rec
            rec.startRecording()
            val samples = ShortArray(1600)
            val bytes = ByteArray(samples.size * 2)
            while (true) {
                val read = rec.read(samples, 0, samples.size)
                if (read < 0) break
                if (read == 0) continue
                var index = 0
                while (index < read) {
                    val value = samples[index].toInt()
                    bytes[index * 2] = (value and 0xFF).toByte()
                    bytes[index * 2 + 1] = ((value shr 8) and 0xFF).toByte()
                    index++
                }
                output.write(bytes, 0, read * 2)
                output.flush()
            }
        } catch (t: Throwable) {
            // The app closed the socket, or the call ended.
        } finally {
            try { recorder?.stop() } catch (_: Throwable) {}
            try { recorder?.release() } catch (_: Throwable) {}
            try { socket?.close() } catch (_: Throwable) {}
            exitProcess(0)
        }
    }

    private fun openRecorder(): AudioRecord? {
        val sources = intArrayOf(SOURCE_VOICE_DOWNLINK, SOURCE_VOICE_CALL)
        for (source in sources) {
            try {
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
                val minimum = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufferSize = if (minimum > 0) minimum * 4 else SAMPLE_RATE
                val record = AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferSize)
                    .build()
                if (record.state == AudioRecord.STATE_INITIALIZED) return record
                try { record.release() } catch (_: Throwable) {}
            } catch (_: Throwable) {
                // Try the next source.
            }
        }
        return null
    }
}
