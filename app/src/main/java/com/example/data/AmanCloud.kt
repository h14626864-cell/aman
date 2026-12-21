package com.example.data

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
 * The shared side of Aman: who is who, and which numbers are reported.
 *
 * Supabase REST (PostgREST) over plain HTTPS, so the app carries no extra SDK. The publishable
 * key is safe in the APK by design; row level security on the tables is what actually protects
 * the data.
 */
object AmanCloud {
    private const val TAG = "AmanCloud"
    private const val TABLE_PROFILES = "profiles"
    private const val TABLE_NUMBERS = "reported_numbers"

    val isConfigured: Boolean
        get() = com.example.BuildConfig.SUPABASE_URL.isNotBlank() &&
            com.example.BuildConfig.SUPABASE_ANON_KEY.isNotBlank()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun url(path: String) =
        com.example.BuildConfig.SUPABASE_URL.trimEnd('/') + "/rest/v1/" + path

    private fun headers(builder: Request.Builder) = builder
        .addHeader("apikey", com.example.BuildConfig.SUPABASE_ANON_KEY)
        .addHeader("Authorization", "Bearer " + com.example.BuildConfig.SUPABASE_ANON_KEY)
        .addHeader("Content-Type", "application/json")

    /** Creates or updates this person's profile and returns its id. */
    suspend fun upsertProfile(
        phone: String,
        name: String,
        kind: String,
        age: Int
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isConfigured) {
            return@withContext Result.failure(IllegalStateException("مفيش اتصال بالسيرفر دلوقتي"))
        }
        try {
            val body = JSONArray().put(
                JSONObject().apply {
                    put("phone", phone)
                    put("name", name)
                    put("kind", kind)
                    put("age", age)
                }
            ).toString()
            val request = headers(
                Request.Builder()
                    .url(url(TABLE_PROFILES + "?on_conflict=phone"))
                    .addHeader("Prefer", "resolution=merge-duplicates,return=representation")
                    .post(body.toRequestBody("application/json".toMediaType()))
            ).build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.w(TAG, "upsertProfile HTTP ${response.code}: ${text.take(200)}")
                    return@withContext Result.failure(IllegalStateException("مش قادر أسجل دلوقتي — جرّب تاني"))
                }
                val id = try {
                    JSONArray(text).optJSONObject(0)?.optString("id").orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                if (id.isBlank()) {
                    Result.failure(IllegalStateException("التسجيل ما اكتملش — جرّب تاني"))
                } else {
                    Result.success(id)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "upsertProfile failed: ${t.javaClass.simpleName}")
            Result.failure(IllegalStateException("مفيش نت دلوقتي — جرّب لما النت يرجع"))
        }
    }

    /** Looks up the name behind a number, the way a caller-ID app does. */
    suspend fun nameForNumber(phone: String): Result<String?> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext Result.success(null)
        try {
            val request = headers(
                Request.Builder().url(url(TABLE_PROFILES + "?phone=eq." + phone + "&select=name&limit=1")).get()
            ).build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) return@withContext Result.success(null)
                val name = try {
                    JSONArray(text).optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() }
                } catch (_: Throwable) {
                    null
                }
                Result.success(name)
            }
        } catch (_: Throwable) {
            Result.success(null)
        }
    }

    /** Files a scam report; the row feeds the public list and the family alerts. */
    suspend fun reportNumber(
        phone: String,
        kind: String,
        reporterId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isConfigured) {
            return@withContext Result.failure(IllegalStateException("مفيش اتصال بالسيرفر دلوقتي"))
        }
        try {
            val body = JSONObject().apply {
                put("phone", phone)
                put("kind", kind)
                put("reporter_id", reporterId)
            }.toString()
            val request = headers(
                Request.Builder()
                    .url(url(TABLE_NUMBERS))
                    .addHeader("Prefer", "return=minimal")
                    .post(body.toRequestBody("application/json".toMediaType()))
            ).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) Result.success(Unit)
                else Result.failure(IllegalStateException("البلاغ ماسجلش — جرّب تاني"))
            }
        } catch (_: Throwable) {
            Result.failure(IllegalStateException("مفيش نت دلوقتي"))
        }
    }
}
