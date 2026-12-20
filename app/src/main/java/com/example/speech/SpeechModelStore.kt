package com.example.speech

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The on-device Arabic recogniser needs a language model (~100 MB). Bundling it would double
 * the APK, so it is downloaded once, unpacked into app storage, and used offline from then on.
 * Nothing else leaves the phone: recognition itself runs locally.
 */
object SpeechModelStore {
    /**
     * The model is served from the app's own GitHub release first: that host is reachable from
     * networks where alphacephei.com is slow or blocked, and it is the same host the APK came
     * from. The upstream URL stays as a fallback.
     */
    private val SOURCES = listOf(
        "https://github.com/h14626864-cell/aman/releases/download/model-ar-v1/vosk-model-ar.zip",
        "https://alphacephei.com/vosk/models/vosk-model-small-ar-0.3.zip"
    )
    private const val FOLDER = "vosk-ar"

    fun modelDir(context: Context): File = File(context.filesDir, FOLDER)

    fun isReady(context: Context): Boolean {
        val dir = modelDir(context)
        return File(dir, "am/final.mdl").exists() && File(dir, "conf").isDirectory
    }

    /**
     * A build can carry the model inside the APK (assets/vosk-model-ar.zip) so the user never
     * downloads anything. Unpacking takes a few seconds and happens once.
     */
    fun installFromAssets(context: Context): Boolean = try {
        val stream = context.assets.open("vosk-model-ar.zip")
        val target = modelDir(context)
        target.deleteRecursively()
        target.mkdirs()
        stream.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.substringAfter('/', missingDelimiterValue = "")
                    if (name.isNotEmpty()) {
                        val out = File(target, name)
                        if (entry.isDirectory) out.mkdirs() else {
                            out.parentFile?.mkdirs()
                            FileOutputStream(out).use { zip.copyTo(it) }
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
        isReady(context)
    } catch (_: Throwable) {
        false
    }

    /** True when the model is ready, unpacking the bundled copy first if there is one. */
    suspend fun ensureInstalled(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (isReady(context)) return@withContext true
        val bundled = try {
            context.assets.open("vosk-model-ar.zip").close()
            true
        } catch (_: Throwable) {
            false
        }
        if (bundled) installFromAssets(context) else false
    }

    /** Downloads and unpacks the model. [onProgress] gets 0..1, or -1 while unpacking. */
    suspend fun install(
        context: Context,
        onProgress: (Float) -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val target = modelDir(context)
            val temp = File(context.cacheDir, "vosk-model.zip")
            val client = OkHttpClient.Builder()
                .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            var lastError = "التحميل فشل"
            var downloaded = false
            for (source in SOURCES) {
                if (downloaded) break
                try {
                    val request = Request.Builder().url(source).build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            lastError = "التحميل فشل: HTTP ${response.code}"
                            return@use
                        }
                        val body = response.body ?: run {
                            lastError = "التحميل فشل: مفيش بيانات"
                            return@use
                        }
                        val total = body.contentLength()
                        body.byteStream().use { input ->
                            FileOutputStream(temp).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var written = 0L
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                    written += read
                                    if (total > 0) {
                                        onProgress((written.toFloat() / total).coerceIn(0f, 1f))
                                    }
                                }
                                downloaded = written > 1_000_000L
                                if (!downloaded) lastError = "التحميل ناقص — جرّب تاني"
                            }
                        }
                    }
                } catch (t: Throwable) {
                    lastError = "${t.javaClass.simpleName}: ${t.message ?: "مش قادر أوصل للسيرفر"}"
                    onProgress(0f)
                }
            }
            if (!downloaded) {
                temp.delete()
                return@withContext Result.failure(IllegalStateException(lastError))
            }
            onProgress(-1f)
            target.deleteRecursively()
            target.mkdirs()
            ZipInputStream(temp.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    // The archive holds one top folder; drop it so the model sits at the root.
                    val name = entry.name.substringAfter('/', missingDelimiterValue = "")
                    if (name.isEmpty()) {
                        zip.closeEntry()
                        continue
                    }
                    val out = File(target, name)
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { fileOut -> zip.copyTo(fileOut) }
                    }
                    zip.closeEntry()
                }
            }
            temp.delete()
            if (!isReady(context)) {
                return@withContext Result.failure(
                    IllegalStateException("الموديل نزل بس ناقص — جرّب تاني")
                )
            }
            Result.success(Unit)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
