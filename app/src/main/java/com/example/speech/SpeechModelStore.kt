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
    private const val URL = "https://alphacephei.com/vosk/models/vosk-model-small-ar-0.3.zip"
    private const val FOLDER = "vosk-ar"

    fun modelDir(context: Context): File = File(context.filesDir, FOLDER)

    fun isReady(context: Context): Boolean {
        val dir = modelDir(context)
        return File(dir, "am/final.mdl").exists() && File(dir, "conf").isDirectory
    }

    /** Downloads and unpacks the model. [onProgress] gets 0..1, or -1 while unpacking. */
    suspend fun install(
        context: Context,
        onProgress: (Float) -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val target = modelDir(context)
            val temp = File(context.cacheDir, "vosk-model.zip")
            val client = OkHttpClient.Builder().build()
            val request = Request.Builder().url(URL).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("التحميل فشل: HTTP ${response.code}")
                    )
                }
                val body = response.body ?: return@withContext Result.failure(
                    IllegalStateException("التحميل فشل: مفيش بيانات")
                )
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
                            if (total > 0) onProgress((written.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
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
