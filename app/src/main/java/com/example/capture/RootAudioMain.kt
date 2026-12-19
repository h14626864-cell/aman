package com.example.capture

import android.media.AudioFormat
import android.media.AudioRecord
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket
import java.nio.charset.StandardCharsets
import kotlin.system.exitProcess

/**
 * Entry point for the root-spawned recorder.
 *
 * Started by [RootFarEndCapture] as:
 *   su -c "CLASSPATH=<app.apk> /system/bin/app_process /system/bin com.example.capture.RootAudioMain <port>"
 * Runs as uid 0, which passes the CAPTURE_AUDIO_OUTPUT check, so VOICE_DOWNLINK (the other
 * party) can be recorded directly instead of listening to the loudspeaker with the microphone.
 *
 * The capture token arrives on stdin, written by the app right after it starts this process.
 * It is echoed back over the loopback socket as the first line, before a single PCM byte, so
 * the app can tell this recorder apart from any other app that finds the port. Without a
 * token this process refuses to run rather than streaming unauthenticated call audio.
 */
object RootAudioMain {

    private const val SAMPLE_RATE = 16000
    private const val SOURCE_VOICE_DOWNLINK = 3
    private const val SOURCE_VOICE_CALL = 4

    @JvmStatic
    fun main(args: Array<String>) {
        val port = args.getOrNull(0)?.toIntOrNull() ?: exitProcess(2)
        val token = readToken() ?: exitProcess(4)
        var socket: Socket? = null
        var recorder: AudioRecord? = null
        try {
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
            // The app side closed the socket, the token was refused, or the call ended.
        } finally {
            try { recorder?.stop() } catch (_: Throwable) {}
            try { recorder?.release() } catch (_: Throwable) {}
            try { socket?.close() } catch (_: Throwable) {}
            exitProcess(0)
        }
    }

    /** First line of stdin, or null when the app did not hand one over. */
    private fun readToken(): String? = try {
        val reader = BufferedReader(InputStreamReader(System.`in`, StandardCharsets.US_ASCII))
        val line = reader.readLine()
        if (line.isNullOrBlank() || line.length < 32 || line.length > 128) null else line.trim()
    } catch (t: Throwable) {
        null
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
            } catch (t: Throwable) {
                // Try the next source.
            }
        }
        return null
    }
}
