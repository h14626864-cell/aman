package com.example.ml

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.audio.FftMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pyvo 1.7 contract (hamza-talal/pyvo-v1.7, Egyptian-Arabic synthetic speech detector).
 * Everything here mirrors PREPROCESSING.md, harness.py, speech_gate.py and thresholds.json.
 */
object PyvoConfig {
    const val SAMPLE_RATE = 16000
    const val WINDOW = 64600            // 4.0375 s
    const val N_FFT = 512
    const val HOP = 160
    const val N_MELS = 64
    const val F_MIN = 20.0
    const val F_MAX = 7600.0
    const val FRAMES = 404              // 1 + WINDOW / HOP

    // Decision thresholds (thresholds.json). fake_prob is a confidence score, not a calibrated probability.
    const val TAU_LO = 0.7000f          // <= human
    const val TAU_HI = 0.9138f          // >= synthetic
    const val N_WINDOWS_FULL_CLIP = 3

    // speech_gate.py
    const val GATE_FRAME = 400
    const val GATE_HOP = 160
    const val MIN_ACTIVE_S_CLIP = 1.0f
    const val WINDOW_MIN_ACTIVE_S = 0.15f
    const val MAX_FLATNESS = 0.45f
    const val ABS_FLOOR = 0.00316f

    const val INPUT_NAME = "logmel"

    // Asset candidates, first match wins. The float32 model needs its .onnx.data file next to it.
    const val ASSET_FP16 = "models/pyvo17_fp16.onnx"
    const val ASSET_FP32 = "models/pyvo17.onnx"
    const val ASSET_FP32_DATA = "models/pyvo17.onnx.data"
    const val IMPORTED_FILE = "pyvo_imported.onnx"

    /** Maps a Pyvo score to the 0..1 "synthetic indicator" used by the UI. */
    fun indicatorFromScore(p: Float): Float {
        val x = p.coerceIn(0f, 1f)
        return when {
            x <= TAU_LO -> 0.05f + 0.20f * (x / TAU_LO)
            x < TAU_HI -> 0.25f + 0.45f * ((x - TAU_LO) / (TAU_HI - TAU_LO))
            else -> (0.70f + 0.25f * ((x - TAU_HI) / (1f - TAU_HI))).coerceAtMost(0.95f)
        }
    }

    /** Score in the "higher = more human" space the existing Test Lab expects. */
    fun humanScore(p: Float): Float {
        val c = p.coerceIn(1e-6f, 1f - 1e-6f)
        return ln((1f - c) / c)
    }
}

enum class PyvoStatus { OK, NO_SPEECH, MODEL_NOT_LOADED, ERROR }
enum class PyvoVerdict { HUMAN_REAL, AI_GENERATED, INCONCLUSIVE }

data class PyvoResult(
    val status: PyvoStatus,
    val pSynth: Float? = null,
    val verdict: PyvoVerdict? = null,
    val activeSec: Float = 0f,
    val flatness: Float = 1f
)

private data class GateOutcome(val pass: Boolean, val activeSec: Float, val flatness: Float)

class PyvoDetector(private val context: Context) : AntiSpoofDetector {

    companion object {
        private const val TAG = "PyvoDetector"

        // ---- Pre-computed tables (built once) ----
        private val hann512: FloatArray = FloatArray(PyvoConfig.N_FFT) { i ->
            // periodic Hann (torch.hann_window default)
            (0.5 - 0.5 * cos(2.0 * PI * i / PyvoConfig.N_FFT)).toFloat()
        }
        private const val N_FREQS = PyvoConfig.N_FFT / 2 + 1

        /** torchaudio.functional.melscale_fbanks(htk, norm=None): [nFreqs][nMels]. */
        private val melFilter: Array<FloatArray> by lazy {
            fun hz2mel(f: Double) = 2595.0 * log10(1.0 + f / 700.0)
            fun mel2hz(m: Double) = 700.0 * (10.0.pow(m / 2595.0) - 1.0)
            val nPts = PyvoConfig.N_MELS + 2
            val mMin = hz2mel(PyvoConfig.F_MIN)
            val mMax = hz2mel(PyvoConfig.F_MAX)
            val fPts = DoubleArray(nPts) { mel2hz(mMin + (mMax - mMin) * it / (nPts - 1)) }
            val fDiff = DoubleArray(nPts - 1) { fPts[it + 1] - fPts[it] }
            val allFreqs = DoubleArray(N_FREQS) { (PyvoConfig.SAMPLE_RATE / 2.0) * it / (N_FREQS - 1) }
            Array(N_FREQS) { k ->
                FloatArray(PyvoConfig.N_MELS) { m ->
                    val down = -(fPts[m] - allFreqs[k]) / fDiff[m]
                    val up = (fPts[m + 2] - allFreqs[k]) / fDiff[m + 1]
                    max(0.0, min(down, up)).toFloat()
                }
            }
        }

        // 400-point DFT tables for the speech gate's flatness measure (numpy hanning is symmetric).
        private val gateWin: FloatArray = FloatArray(PyvoConfig.GATE_FRAME) { i ->
            (0.5 - 0.5 * cos(2.0 * PI * i / (PyvoConfig.GATE_FRAME - 1))).toFloat()
        }
        private val dftCos: Array<FloatArray> by lazy {
            Array(PyvoConfig.GATE_FRAME / 2 + 1) { k ->
                FloatArray(PyvoConfig.GATE_FRAME) { n -> cos(2.0 * PI * k * n / PyvoConfig.GATE_FRAME).toFloat() }
            }
        }
        private val dftSin: Array<FloatArray> by lazy {
            Array(PyvoConfig.GATE_FRAME / 2 + 1) { k ->
                FloatArray(PyvoConfig.GATE_FRAME) { n -> sin(2.0 * PI * k * n / PyvoConfig.GATE_FRAME).toFloat() }
            }
        }
    }

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var inputIsFp16 = false
    private var modelLabel = "Pyvo 1.7"

    override var isModelLoaded: Boolean = false
        private set
    override var loadDiagnosticMessage: String = "Not initialized"
        private set
    override val engineName: String
        get() = if (isModelLoaded) "Pyvo 1.7 (on-device)" else "Pyvo 1.7 (model file missing)"

    // Live buffer: last WINDOW samples of the call, as floats in [-1, 1].
    private val history = FloatArray(PyvoConfig.WINDOW)
    private var historyCount = 0

    init {
        tryLoadModel()
    }

    // ------------------------------------------------------------------ model loading

    @Synchronized
    fun tryLoadModel() {
        try { session?.close() } catch (_: Exception) {}
        session = null
        isModelLoaded = false

        val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
        try {
            val environment = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }

            val imported = File(modelsDir, PyvoConfig.IMPORTED_FILE)
            val created: OrtSession = when {
                imported.exists() && imported.length() > 1024L -> {
                    modelLabel = "imported"
                    environment.createSession(imported.absolutePath, opts)
                }
                assetExists(PyvoConfig.ASSET_FP16) || assetExists(PyvoConfig.ASSET_FP32) -> {
                    var fromFp16: OrtSession? = null
                    if (assetExists(PyvoConfig.ASSET_FP16)) {
                        try {
                            fromFp16 = environment.createSession(readAsset(PyvoConfig.ASSET_FP16), opts)
                            modelLabel = "fp16"
                        } catch (e: Throwable) {
                            Log.w(TAG, "fp16 Pyvo model failed to load, trying float32", e)
                        }
                    }
                    fromFp16 ?: run {
                        // external-data models must be loaded from a path so ORT can find the .data file
                        modelLabel = "fp32"
                        val onnx = File(modelsDir, "pyvo17.onnx")
                        copyAsset(PyvoConfig.ASSET_FP32, onnx)
                        if (assetExists(PyvoConfig.ASSET_FP32_DATA)) {
                            copyAsset(PyvoConfig.ASSET_FP32_DATA, File(modelsDir, "pyvo17.onnx.data"))
                        }
                        environment.createSession(onnx.absolutePath, opts)
                    }
                }
                else -> {
                    loadDiagnosticMessage =
                        "Pyvo model not found: put pyvo17_fp16.onnx (or pyvo17.onnx + pyvo17.onnx.data) in assets/models/"
                    return
                }
            }

            val inName = created.inputNames.firstOrNull { it == PyvoConfig.INPUT_NAME } ?: created.inputNames.first()
            val info = created.inputInfo[inName]?.info as? TensorInfo
            inputIsFp16 = info?.type == OnnxJavaType.FLOAT16

            env = environment
            session = created
            isModelLoaded = true
            loadDiagnosticMessage = "Loaded Pyvo ($modelLabel, input ${info?.type})"
            Log.i(TAG, loadDiagnosticMessage)
        } catch (e: Throwable) {
            isModelLoaded = false
            loadDiagnosticMessage = "Pyvo load error: ${e.message ?: e.javaClass.simpleName}"
            Log.w(TAG, "Failed to load Pyvo model", e)
        }
    }

    private fun assetExists(path: String): Boolean = try {
        context.assets.open(path).use { true }
    } catch (_: Exception) { false }

    private fun readAsset(path: String): ByteArray = context.assets.open(path).use { it.readBytes() }

    private fun copyAsset(path: String, dest: File) {
        if (dest.exists() && dest.length() > 0L) return
        context.assets.open(path).use { input -> dest.outputStream().use { input.copyTo(it) } }
    }

    override fun importExternalModel(uri: Uri): Boolean {
        return try {
            val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
            val dest = File(modelsDir, PyvoConfig.IMPORTED_FILE)
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { input.copyTo(it) }
            }
            tryLoadModel()
            isModelLoaded
        } catch (e: Exception) {
            loadDiagnosticMessage = "Import failed: ${e.message}"
            Log.e(TAG, "Failed importing Pyvo model", e)
            false
        }
    }

    // ------------------------------------------------------------------ live API (4 s cadence)

    @Synchronized
    fun resetSession() {
        historyCount = 0
    }

    /**
     * Appends one chunk of call audio (normally 4 s) and scores the latest 64,600-sample window.
     * The first chunk is shorter than a window, so it is reflect-padded exactly as the reference does.
     */
    suspend fun analyzeLiveChunk(pcm16: ShortArray): PyvoResult = withContext(Dispatchers.Default) {
        val window: FloatArray
        synchronized(this@PyvoDetector) {
            appendToHistory(pcm16)
            window = currentWindowLocked()
        }
        scoreWindow(window)
    }

    private fun appendToHistory(pcm16: ShortArray) {
        val w = PyvoConfig.WINDOW
        if (pcm16.size >= w) {
            for (i in 0 until w) history[i] = pcm16[pcm16.size - w + i] / 32768f
            historyCount = w
            return
        }
        val keep = min(historyCount, w - pcm16.size)
        if (keep > 0 && historyCount > keep) {
            System.arraycopy(history, historyCount - keep, history, 0, keep)
        }
        for (i in pcm16.indices) history[keep + i] = pcm16[i] / 32768f
        historyCount = keep + pcm16.size
    }

    private fun currentWindowLocked(): FloatArray {
        val w = PyvoConfig.WINDOW
        if (historyCount >= w) return history.copyOf(w)
        return reflectPadEnd(history.copyOf(historyCount), w)
    }

    // ------------------------------------------------------------------ AntiSpoofDetector (Test Lab)

    override suspend fun analyzeRawChunk(rawPcm16: ShortArray, snrEstimateDb: Float?): AntiSpoofChunkResult =
        withContext(Dispatchers.Default) {
            val gate = AntiSpoofConfig.evaluateQualityGate(rawPcm16, snrEstimateDb)
            if (!isModelLoaded || rawPcm16.isEmpty()) {
                return@withContext AntiSpoofChunkResult(null, qualityGate = gate, modelLoaded = isModelLoaded)
            }
            val f = FloatArray(rawPcm16.size) { rawPcm16[it] / 32768f }
            val w = lastWindow(f)
            val r = scoreWindow(w)
            val p = r.pSynth
            AntiSpoofChunkResult(
                score = p?.let { PyvoConfig.humanScore(it) },
                qualityGate = gate,
                modelLoaded = true
            )
        }

    /** Full-clip scoring as in harness.py: whole-clip gate, up to three windows, highest score wins. */
    override suspend fun scoreFullClip(rawPcm16: ShortArray): Float? = withContext(Dispatchers.Default) {
        if (!isModelLoaded || rawPcm16.isEmpty()) return@withContext null
        val a = FloatArray(rawPcm16.size) { rawPcm16[it] / 32768f }
        val g = gate(a, PyvoConfig.MIN_ACTIVE_S_CLIP)
        if (!g.pass) return@withContext null
        val windows = clipWindows(a)
        var best: Float? = null
        for (w in windows) {
            val p = runModel(w) ?: continue
            best = if (best == null) p else max(best, p)
        }
        best?.let { PyvoConfig.humanScore(it) }
    }

    override fun release() {
        try { session?.close() } catch (_: Exception) {}
        session = null
        isModelLoaded = false
    }

    // ------------------------------------------------------------------ core scoring

    private fun scoreWindow(window: FloatArray): PyvoResult {
        if (!isModelLoaded) return PyvoResult(PyvoStatus.MODEL_NOT_LOADED)
        val g = gate(window, PyvoConfig.WINDOW_MIN_ACTIVE_S)
        if (!g.pass) return PyvoResult(PyvoStatus.NO_SPEECH, activeSec = g.activeSec, flatness = g.flatness)
        val p = runModel(window) ?: return PyvoResult(PyvoStatus.ERROR, activeSec = g.activeSec, flatness = g.flatness)
        val verdict = when {
            p <= PyvoConfig.TAU_LO -> PyvoVerdict.HUMAN_REAL
            p >= PyvoConfig.TAU_HI -> PyvoVerdict.AI_GENERATED
            else -> PyvoVerdict.INCONCLUSIVE
        }
        return PyvoResult(PyvoStatus.OK, p, verdict, g.activeSec, g.flatness)
    }

    private fun lastWindow(a: FloatArray): FloatArray {
        val w = PyvoConfig.WINDOW
        return if (a.size >= w) a.copyOfRange(a.size - w, a.size) else reflectPadEnd(a, w)
    }

    private fun clipWindows(a: FloatArray): List<FloatArray> {
        val w = PyvoConfig.WINDOW
        if (a.size <= w) return listOf(reflectPadEnd(a, w))
        val k = PyvoConfig.N_WINDOWS_FULL_CLIP
        return (0 until k).map { i ->
            val st = ((a.size - w).toDouble() * i / (k - 1)).toInt() // linspace(0, n-W, k).astype(int)
            a.copyOfRange(st, st + w)
        }
    }

    /** np.pad(a, (0, W - n), mode="reflect"); repeats the reflection when the pad exceeds n - 1. */
    private fun reflectPadEnd(a: FloatArray, target: Int): FloatArray {
        val n = a.size
        if (n >= target) return a
        if (n <= 1) return FloatArray(target) { if (n == 1) a[0] else 0f }
        val out = FloatArray(target)
        System.arraycopy(a, 0, out, 0, n)
        val period = 2 * (n - 1)
        for (i in n until target) {
            var m = i % period
            if (m >= n) m = period - m
            out[i] = a[m]
        }
        return out
    }

    // ------------------------------------------------------------------ speech gate (speech_gate.py)

    private fun gate(a: FloatArray, minActiveS: Float): GateOutcome {
        val frame = PyvoConfig.GATE_FRAME
        val hop = PyvoConfig.GATE_HOP
        val x = if (a.size < frame) a.copyOf(frame) else a
        val nFr = 1 + (x.size - frame) / hop
        val rms = FloatArray(nFr)
        for (i in 0 until nFr) {
            var s = 0.0
            val off = i * hop
            for (j in 0 until frame) { val v = x[off + j].toDouble(); s += v * v }
            rms[i] = sqrt(s / frame + 1e-12).toFloat()
        }
        val sorted = rms.sortedArray()
        val pos = 0.10 * (sorted.size - 1) // numpy percentile, linear interpolation
        val lo = pos.toInt()
        val hi = min(lo + 1, sorted.size - 1)
        val noiseFloor = (sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo)).toFloat()
        val thr = max(PyvoConfig.ABS_FLOOR, noiseFloor * 3f)

        val activeIdx = ArrayList<Int>()
        for (i in 0 until nFr) if (rms[i] > thr) activeIdx.add(i)
        val activeS = activeIdx.size * hop.toFloat() / PyvoConfig.SAMPLE_RATE

        var flatness = 1f
        if (activeIdx.isNotEmpty()) {
            var sum = 0.0
            var cnt = 0
            val buf = FloatArray(frame)
            var t = 0
            while (t < activeIdx.size) { // fr[active][::3]
                val off = activeIdx[t] * hop
                for (j in 0 until frame) buf[j] = x[off + j] * gateWin[j]
                var logSum = 0.0
                var magSum = 0.0
                val bins = frame / 2 + 1
                for (k in 0 until bins) {
                    var re = 0f
                    var im = 0f
                    val c = dftCos[k]
                    val s = dftSin[k]
                    for (j in 0 until frame) { re += buf[j] * c[j]; im -= buf[j] * s[j] }
                    val mag = sqrt((re * re + im * im).toDouble()) + 1e-12
                    logSum += ln(mag)
                    magSum += mag
                }
                sum += exp(logSum / bins) / (magSum / bins)
                cnt++
                t += 3
            }
            flatness = (sum / cnt).toFloat()
        }
        val pass = activeS >= minActiveS && flatness <= PyvoConfig.MAX_FLATNESS
        return GateOutcome(pass, activeS, flatness)
    }

    // ------------------------------------------------------------------ log-mel + inference

    /** Returns logmel as [N_MELS * FRAMES], mel-major (shape [1, 1, 64, 404]). */
    private fun logMel(w: FloatArray): FloatArray {
        val nFft = PyvoConfig.N_FFT
        val pad = nFft / 2
        val n = w.size
        // centered STFT with reflect padding
        val padded = FloatArray(n + 2 * pad)
        for (i in padded.indices) {
            var idx = i - pad
            if (idx < 0) idx = -idx
            if (idx >= n) idx = 2 * (n - 1) - idx
            padded[i] = w[idx]
        }
        val frames = 1 + n / PyvoConfig.HOP
        val out = FloatArray(PyvoConfig.N_MELS * PyvoConfig.FRAMES)
        val re = FloatArray(nFft)
        val im = FloatArray(nFft)
        val power = FloatArray(N_FREQS)
        val filt = melFilter
        for (t in 0 until min(frames, PyvoConfig.FRAMES)) {
            val off = t * PyvoConfig.HOP
            for (i in 0 until nFft) { re[i] = padded[off + i] * hann512[i]; im[i] = 0f }
            FftMath.fft(re, im)
            for (k in 0 until N_FREQS) power[k] = re[k] * re[k] + im[k] * im[k]
            for (m in 0 until PyvoConfig.N_MELS) {
                var s = 0f
                for (k in 0 until N_FREQS) s += power[k] * filt[k][m]
                out[m * PyvoConfig.FRAMES + t] = ln(s + 1e-6f)
            }
        }
        return out
    }

    @Synchronized
    private fun runModel(window: FloatArray): Float? {
        val activeSession = session ?: return null
        val activeEnv = env ?: return null
        return try {
            val feats = logMel(window)
            val shape = longArrayOf(1L, 1L, PyvoConfig.N_MELS.toLong(), PyvoConfig.FRAMES.toLong())
            val inName = activeSession.inputNames.firstOrNull { it == PyvoConfig.INPUT_NAME }
                ?: activeSession.inputNames.first()

            val tensor: OnnxTensor = if (inputIsFp16) {
                val bb = ByteBuffer.allocateDirect(feats.size * 2).order(ByteOrder.nativeOrder())
                val sb = bb.asShortBuffer()
                for (v in feats) sb.put(floatToHalfBits(v))
                OnnxTensor.createTensor(activeEnv, bb, shape, OnnxJavaType.FLOAT16)
            } else {
                OnnxTensor.createTensor(activeEnv, FloatBuffer.wrap(feats), shape)
            }
            tensor.use { t ->
                activeSession.run(mapOf(inName to t)).use { result ->
                    val out = result[0] as? OnnxTensor ?: return null
                    val fb = out.floatBuffer // converts fp16 outputs to float32
                    if (fb.remaining() < 1) null else fb.get(0).takeIf { it.isFinite() }
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Pyvo inference failed", e)
            null
        }
    }

    private fun floatToHalfBits(f: Float): Short {
        val bits = java.lang.Float.floatToIntBits(f)
        val sign = (bits ushr 16) and 0x8000
        var exp = ((bits ushr 23) and 0xFF) - 127 + 15
        var mant = bits and 0x7FFFFF
        return when {
            exp >= 31 -> (sign or 0x7C00).toShort()            // overflow -> inf
            exp <= 0 -> {
                if (exp < -10) sign.toShort()                   // underflow -> 0
                else {
                    mant = (mant or 0x800000) shr (1 - exp)
                    (sign or ((mant + 0x1000) shr 13)).toShort()
                }
            }
            else -> (sign or (exp shl 10) or ((mant + 0x1000) shr 13)).toShort()
        }
    }
}
