package com.example.speech

import android.content.Context
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer

/**
 * Turns the call audio that Aman already captures into live text, on the device.
 *
 * The engine is fed the same 16 kHz mono PCM frames the detector analyses, so it works the
 * same on the direct route (the caller's own downlink) and on the speaker + microphone route.
 * Partial results arrive every few frames, which is what makes a keyword alert fire while the
 * word is still being said rather than after the call.
 */
class LiveSpeechEngine(
    private val context: Context,
    private val keywords: List<String>,
    private val onPartial: (String) -> Unit,
    private val onKeyword: (String) -> Unit,
    private val onText: (String) -> Unit
) {
    private companion object {
        const val TAG = "LiveSpeechEngine"
        const val SAMPLE_RATE = 16_000f
        /** How long one keyword stays quiet before it may alert again. */
        const val REPEAT_GUARD_MS = 20_000L
    }

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "aman-speech").apply { priority = Thread.NORM_PRIORITY - 1 }
    }
    private val running = AtomicBoolean(false)
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private val normalizedKeywords = keywords.map { it to ArabicText.normalize(it) }
        .filter { it.second.isNotBlank() }
    private val lastAlertAt = HashMap<String, Long>()
    private var lastPartial = ""
    private var accumulated = StringBuilder()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        worker.execute {
            try {
                if (!SpeechModelStore.isReady(context)) {
                    Log.w(TAG, "speech model not installed; live transcript is off")
                    running.set(false)
                    return@execute
                }
                val loaded = Model(SpeechModelStore.modelDir(context).absolutePath)
                model = loaded
                // A restricted grammar keeps the decoder focused on the words that matter and
                // is much cheaper than open dictation. Not every model build supports it, so a
                // plain recogniser is the fallback and matching happens on the text.
                recognizer = try {
                    val grammar = buildGrammar()
                    Recognizer(loaded, SAMPLE_RATE, grammar)
                } catch (t: Throwable) {
                    Log.i(TAG, "grammar decoding unavailable (${t.javaClass.simpleName}); using open dictation")
                    Recognizer(loaded, SAMPLE_RATE)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "could not load the speech model: ${t.javaClass.simpleName}: ${t.message}")
                running.set(false)
                release()
            }
        }
    }

    private fun buildGrammar(): String {
        val words = normalizedKeywords.map { it.first }.filter { it.isNotBlank() }
        if (words.isEmpty()) return "[]"
        val json = StringBuilder("[")
        words.forEachIndexed { index, word ->
            if (index > 0) json.append(',')
            json.append(JSONObject.quote(word))
        }
        json.append(",\"[unk]\"]")
        return json.toString()
    }

    /** Feed one frame of 16 kHz mono PCM16. Safe to call from any thread. */
    fun feed(pcm: ShortArray, length: Int = pcm.size) {
        if (!running.get() || length <= 0) return
        val copy = pcm.copyOf(length)
        worker.execute {
            val rec = recognizer ?: return@execute
            try {
                val finished = rec.acceptWaveForm(copy, copy.size)
                if (finished) {
                    val text = parseText(rec.result, "text")
                    if (text.isNotBlank()) {
                        accumulated.append(' ').append(text)
                        if (accumulated.length > 4_000) {
                            accumulated = StringBuilder(accumulated.substring(accumulated.length - 2_000))
                        }
                        onText(accumulated.toString().trim())
                        lastPartial = ""
                    }
                } else {
                    val partial = parseText(rec.partialResult, "partial")
                    if (partial.isNotBlank() && partial != lastPartial) {
                        lastPartial = partial
                        onPartial(partial)
                        checkKeywords(partial)
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "frame dropped: ${t.javaClass.simpleName}")
            }
        }
    }

    private fun checkKeywords(text: String) {
        val normalized = ArabicText.normalize(text)
        if (normalized.isEmpty()) return
        val now = System.currentTimeMillis()
        for ((original, needle) in normalizedKeywords) {
            if (!ArabicText.containsKeyword(normalized, needle)) continue
            val last = lastAlertAt[needle] ?: 0L
            if (now - last < REPEAT_GUARD_MS) continue
            lastAlertAt[needle] = now
            onKeyword(original)
        }
    }

    private fun parseText(json: String?, field: String): String = try {
        if (json.isNullOrBlank()) "" else JSONObject(json).optString(field, "")
    } catch (_: Throwable) {
        ""
    }

    fun stop() {
        running.set(false)
        worker.execute { release() }
    }

    private fun release() {
        try { recognizer?.close() } catch (_: Throwable) {}
        recognizer = null
        try { model?.close() } catch (_: Throwable) {}
        model = null
    }
}
