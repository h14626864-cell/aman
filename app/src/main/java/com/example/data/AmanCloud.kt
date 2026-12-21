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

/** A number the service publishes as the real line of a company or a service. */
data class OfficialNumber(
    val number: String,
    val nameAr: String,
    val nameEn: String,
    val category: String
) {
    companion object {
        /** Shown when the shared list cannot be reached, so the screen is never empty. */
        val builtIn = listOf(
            OfficialNumber("122", "الشرطة", "Police", "emergency"),
            OfficialNumber("123", "الإسعاف", "Ambulance", "emergency"),
            OfficialNumber("180", "المطافي", "Fire brigade", "emergency"),
            OfficialNumber("110", "أورنج", "Orange Egypt", "telecom"),
            OfficialNumber("111", "المصرية للاتصالات WE", "Telecom Egypt WE", "telecom"),
            OfficialNumber("168", "فودافون", "Vodafone Egypt", "telecom"),
            OfficialNumber("16555", "اتصالات", "Etisalat Egypt", "telecom")
        )
    }
}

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
    private const val TABLE_OFFICIAL = "official_numbers"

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

    /** The number written several ways, so a stored +20… still matches a 0… call. */
    private fun phoneCandidates(phone: String): List<String> {
        val raw = phone.trim()
        val digits = raw.filter { it.isDigit() }
        val out = LinkedHashSet<String>()
        if (raw.isNotEmpty()) out.add(raw)
        if (digits.isNotEmpty()) out.add(digits)
        if (digits.startsWith("20") && digits.length > 10) out.add("0" + digits.removePrefix("20"))
        if (digits.startsWith("0") && digits.length > 9) out.add("20" + digits.removePrefix("0"))
        if (digits.isNotEmpty() && !raw.startsWith("+")) out.add("+" + digits)
        return out.toList()
    }

    private suspend fun lookupProfileName(candidate: String): String? = withContext(Dispatchers.IO) {
        try {
            val request = headers(
                Request.Builder()
                    .url(url(TABLE_PROFILES + "?phone=eq." + candidate + "&select=name&limit=1"))
                    .get()
            ).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val text = response.body?.string().orEmpty()
                try {
                    JSONArray(text).optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() }
                } catch (_: Throwable) {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun lookupOfficialName(candidate: String): String? = withContext(Dispatchers.IO) {
        try {
            val request = headers(
                Request.Builder()
                    .url(url(TABLE_OFFICIAL + "?number=eq." + candidate + "&select=name_ar,name_en&limit=1"))
                    .get()
            ).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val text = response.body?.string().orEmpty()
                val obj = try {
                    JSONArray(text).optJSONObject(0)
                } catch (_: Throwable) {
                    null
                }
                obj?.optString("name_ar")?.takeIf { it.isNotBlank() }
                    ?: obj?.optString("name_en")?.takeIf { it.isNotBlank() }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Looks up the name behind a number, the way a caller-ID app does. */
    suspend fun nameForNumber(phone: String): Result<String?> {
        if (!isConfigured || phone.isBlank()) return Result.success(null)
        for (candidate in phoneCandidates(phone)) {
            val name = lookupProfileName(candidate)
            if (!name.isNullOrBlank()) return Result.success(name)
        }
        return Result.success(null)
    }

    /**
     * The name to show on a call: the published name of an official line first, then a member's
     * own name. Null when nobody knows the number.
     */
    suspend fun resolveName(phone: String): String? {
        if (!isConfigured || phone.isBlank()) return null
        for (candidate in phoneCandidates(phone)) {
            val official = lookupOfficialName(candidate)
            if (!official.isNullOrBlank()) return official
        }
        return nameForNumber(phone).getOrNull()
    }

    /** The published list of official numbers. */
    suspend fun officialNumbers(): Result<List<OfficialNumber>> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext Result.success(emptyList())
        try {
            val request = headers(
                Request.Builder()
                    .url(url(TABLE_OFFICIAL + "?select=number,name_ar,name_en,category&order=category.asc,number.asc"))
                    .get()
            ).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext Result.success(emptyList())
                val text = response.body?.string().orEmpty()
                val list = try {
                    val array = JSONArray(text)
                    (0 until array.length()).mapNotNull { i ->
                        val obj = array.optJSONObject(i) ?: return@mapNotNull null
                        val number = obj.optString("number")
                        if (number.isBlank()) return@mapNotNull null
                        OfficialNumber(
                            number = number,
                            nameAr = obj.optString("name_ar"),
                            nameEn = obj.optString("name_en"),
                            category = obj.optString("category")
                        )
                    }
                } catch (_: Throwable) {
                    emptyList()
                }
                Result.success(list)
            }
        } catch (_: Throwable) {
            Result.success(emptyList())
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
