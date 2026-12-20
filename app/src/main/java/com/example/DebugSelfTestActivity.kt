package com.example

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.ai.GeminiRiskAnalyzer
import com.example.speech.LiveSpeechEngine
import com.example.speech.SpeechModelStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Debug-only self test, run from a computer over adb:
 *
 *   adb shell am start -n com.aistudio.amanvoice.qrmxkp/.DebugSelfTestActivity
 *
 * It exercises the real code paths that cannot be triggered by tapping the UI on a machine
 * with no microphone: the model download, the on-device recogniser over a recorded Arabic
 * clip ("فيزا بنك تحويل"), the keyword alert, and a live Gemini call with the baked key.
 * Every step is printed to logcat under the tag AMANTEST and shown on screen.
 * Release builds ignore the intent entirely.
 */
class DebugSelfTestActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var output: TextView
    private val log = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.DEBUG) {
            finish()
            return
        }
        val text = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(24, 24, 24, 24)
        }
        output = text
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(text, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        })
        scope.launch { runAll() }
    }

    private fun line(message: String) {
        Log.i("AMANTEST", message)
        log.append(message).append('\n')
        output.text = log.toString()
    }

    private suspend fun runAll() {
        try {
            line("STEP 1 model download starting")
            var lastShown = -1
            val install = SpeechModelStore.install(applicationContext) { progress ->
                val percent = if (progress < 0f) 100 else (progress * 100).toInt()
                if (percent != lastShown && percent % 10 == 0) {
                    lastShown = percent
                    runOnUiThread { line("STEP 1 progress $percent%") }
                }
            }
            line("STEP 1 download result ok=${install.isSuccess} err=${install.exceptionOrNull()?.message ?: "-"}")
            val ready = SpeechModelStore.isReady(applicationContext)
            line("STEP 1 model ready=$ready dir=${SpeechModelStore.modelDir(applicationContext).absolutePath}")

            line("STEP 2 recogniser over the Arabic clip")
            val hits = mutableListOf<String>()
            var transcript = ""
            val engine = LiveSpeechEngine(
                context = applicationContext,
                keywords = listOf("فيزا", "بنك", "تحويل"),
                onPartial = { transcript = it },
                onKeyword = { keyword ->
                    hits.add(keyword)
                    Log.i("AMANTEST", "STEP 3 KEYWORD HIT: $keyword")
                },
                onText = { transcript = it }
            )
            engine.start()
            delay(2500)
            val pcmBytes = assets.open("selftest_ar.pcm").use { it.readBytes() }
            val samples = ShortArray(pcmBytes.size / 2) { index ->
                val low = pcmBytes[index * 2].toInt() and 0xFF
                val high = pcmBytes[index * 2 + 1].toInt()
                ((high shl 8) or low).toShort()
            }
            var offset = 0
            while (offset < samples.size) {
                val count = minOf(1600, samples.size - offset)
                engine.feed(samples.copyOfRange(offset, offset + count), count)
                offset += count
                delay(40)
            }
            delay(3500)
            engine.stop()
            line("STEP 2 transcript=\"${transcript.take(200)}\"")
            line("STEP 3 keyword hits=$hits")
            line("STEP 3 keyword alert ok=${hits.isNotEmpty()}")

            line("STEP 4 Gemini call with the baked key")
            val key = BuildConfig.GEMINI_API_KEY
            line("STEP 4 key present=${key.isNotBlank()} length=${key.length}")
            val verdict = GeminiRiskAnalyzer.analyze(
                key,
                "الو، انا من البنك، محتاج تحويل مبلغ على الفيزا حالا وكود OTP اللي جالك في الرسالة"
            )
            line("STEP 4 result ok=${verdict.isSuccess} risk=${verdict.getOrNull()?.risk ?: "-"} reason=${verdict.getOrNull()?.reason ?: verdict.exceptionOrNull()?.message ?: "-"}")
            line("DONE")
        } catch (t: Throwable) {
            line("FAILED ${t.javaClass.simpleName}: ${t.message}")
            Log.e("AMANTEST", "self test crashed", t)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
