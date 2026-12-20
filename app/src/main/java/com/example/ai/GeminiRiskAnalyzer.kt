package com.example.ai

import android.util.Log
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Optional second opinion on the live transcript, using the user's own Gemini API key.
 *
 * Only text is sent — never audio — and only when the user turns this on and pastes a key.
 */
object GeminiRiskAnalyzer {
    private const val TAG = "GeminiRiskAnalyzer"
    /**
     * Gemini retires model ids over time (gemini-2.0-flash now answers 404). The "-latest"
     * alias follows the current Flash model, and the fixed ids after it are fallbacks in case
     * the alias is ever unavailable.
     */
    private val MODELS = listOf("gemini-flash-latest", "gemini-2.5-flash")
    private fun endpoint(model: String) =
        "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

    data class Verdict(val risk: String, val reason: String)

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun analyze(apiKey: String, transcript: String): Result<Verdict> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) {
                return@withContext Result.failure(IllegalStateException("مفيش مفتاح Gemini"))
            }
            val prompt = buildString {
                append("You are a scam-call detector for an Egyptian Arabic phone call. ")
                append("Read the transcript of what the other person said and decide how likely this call is a scam ")
                append("(asking for money, a transfer, an OTP, card or bank details, a visa payment, impersonating a bank or police, pressure or threats). ")
                append("Answer ONLY with compact JSON: {\"risk\":\"low|medium|high\",\"reason\":\"سبب قصير بالمصري في سطر واحد\"}.\n\nTranscript:\n")
                append(transcript.takeLast(3_000))
            }
            val body = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                }))
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.2)
                    put("responseMimeType", "application/json")
                })
            }.toString()

            var lastError: String = ""
            for (model in MODELS) {
            val request = Request.Builder()
                .url(endpoint(model))
                .addHeader("x-goog-api-key", apiKey.trim())
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val short = text.take(200).replace('\n', ' ')
                        Log.w(TAG, "$model HTTP ${response.code}: $short")
                        lastError = "Gemini رفض الطلب (HTTP ${response.code})"
                        if (response.code == 404) return@use // try the next model id
                        return@withContext Result.failure(IllegalStateException(lastError))
                    }
                    val payload = JSONObject(text)
                    val content = payload.optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optString("text")
                        .orEmpty()
                    if (content.isBlank()) {
                        return@withContext Result.failure(IllegalStateException("Gemini رجّع رد فاضي"))
                    }
                    val json = JSONObject(content)
                    return@withContext Result.success(
                        Verdict(
                            risk = json.optString("risk", "low").lowercase(),
                            reason = json.optString("reason", "")
                        )
                    )
                }
            } catch (t: Throwable) {
                Log.w(TAG, "analysis failed on $model: ${t.javaClass.simpleName}: ${t.message}")
                lastError = t.message ?: "خطأ في الشبكة"
            }
            }
            Result.failure(IllegalStateException(lastError.ifBlank { "Gemini مش متاح دلوقتي" }))
        }
}
