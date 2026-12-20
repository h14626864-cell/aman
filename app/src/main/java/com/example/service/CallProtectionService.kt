package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.AmanGraph
import com.example.InCallActivity
import com.example.MainActivity
import com.example.R
import com.example.audio.FftMath
import com.example.audio.MicCaptureController
import com.example.audio.OpenedAudioRecorder
import com.example.model.RiskLevel
import com.example.pipeline.LiveCallPipeline
import com.example.pipeline.CHUNK_SECONDS
import com.example.pipeline.RawAudioChunk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

object AmanServiceBridge {
    @Volatile
    var activePipeline: LiveCallPipeline? = null
}

/**
 * Foreground Service (`foregroundServiceType="microphone"`) that continuously captures
 * 4-second 16kHz PCM audio chunks during an active phone call and feeds [LiveCallPipeline].
 * - Always resolves the shared pipeline from [AmanGraph] so cold-start incoming calls work reliably.
 * - Disables AcousticEchoCanceler so the remote caller's speakerphone voice is NEVER erased.
 * - Automatically switches audio source (VOICE_RECOGNITION -> MIC) if initial chunks are silenced.
 */
class CallProtectionService : Service() {

    companion object {
        private const val TAG = "CallProtectionService"
        const val CHANNEL_ID = "aman_call_protection_channel"
        const val NOTIFICATION_ID = 7001
        const val ACTION_START = "com.example.action.START_PROTECTION"
        const val ACTION_STOP = "com.example.action.STOP_PROTECTION"
        const val EXTRA_CONTACT_NAME = "extra_contact_name"

        fun start(context: Context, contactName: String) {
            val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                Log.w(TAG, "Skipping CallProtectionService.start: RECORD_AUDIO not granted")
                return
            }
            val intent = Intent(context, CallProtectionService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CONTACT_NAME, contactName)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start CallProtectionService from current app state", e)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, CallProtectionService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val AI_ANALYSIS_INTERVAL_MS = 12_000L
    private val KEYWORD_CHANNEL_ID = "aman_keyword_alerts"
    private val KEYWORD_NOTIFICATION_ID = 4301
    private var captureJob: Job? = null
    private var notificationObserverJob: Job? = null
    private var openedRecorder: OpenedAudioRecorder? = null
    private var farEndStream: com.example.capture.FarEndStream? = null
    private var micFallbackDone = false
    private var speechEngine: com.example.speech.LiveSpeechEngine? = null
    private var aiJob: Job? = null
    @Volatile private var latestTranscript: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCaptureAndSelf()
                return START_NOT_STICKY
            }
            else -> {
                val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (!hasMic) {
                    Log.w(TAG, "Stopping CallProtectionService: RECORD_AUDIO permission missing")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val contact = intent?.getStringExtra(EXTRA_CONTACT_NAME).orEmpty()
                createNotificationChannel()
                val notification = buildNotification(
                    title = "أمان يحمي مكالمتك الآن",
                    body = if (contact.isNotBlank()) "تحليل صوتي مباشر — $contact"
                    else "تحليل صوتي مباشر"
                )
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, notification)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "startForeground failed (background restriction); continuing in-process capture", e)
                }
                startContinuousChunkCapture()
                observeVerdictForNotification()
            }
        }
        return START_STICKY
    }

    private fun resolvePipeline(): LiveCallPipeline {
        val pipeline = AmanGraph.get(applicationContext).pipeline
        AmanServiceBridge.activePipeline = pipeline
        return pipeline
    }

    /**
     * [forceMic] is used when a direct stream dies mid-call: the call must keep being
     * analysed, so the microphone route takes over without retrying the dead one.
     */
    private fun startContinuousChunkCapture(forceMic: Boolean = false) {
        captureJob?.cancel()
        captureJob = serviceScope.launch {
            val pipeline = resolvePipeline()
            startCallContextWatchers(pipeline)
            // Preferred path 1: root. su + app_process recorder streams the call downlink
            // straight into the app, with no second app installed and no speakerphone.
            val rootStream = if (forceMic) null else try {
                com.example.capture.RootFarEndCapture.open(applicationContext)
            } catch (t: Throwable) {
                Log.w(TAG, "Root far-end capture unavailable", t)
                null
            }
            if (rootStream != null) {
                farEndStream = rootStream
                runFarEndCapture(pipeline, rootStream)
                return@launch
            }
            // Preferred path 2: Aman's own ADB session (no root, no helper app). The shell
            // uid holds the call-capture permissions; the helper is started by us.
            //
            // This route lives on Wireless debugging, which only exists while Wi-Fi is up, so
            // without a LAN there is nothing to try: skip straight to speaker + microphone
            // instead of making the user wait for a connection that cannot happen.
            val lan = com.example.adb.hasLanNetwork(this@CallProtectionService)
            val shellStream = if (!lan || forceMic) {
                Log.i(TAG, "No Wi-Fi/Ethernet: skipping the direct ADB route")
                null
            } else {
                try {
                    com.example.capture.ShellFarEndCapture.open(applicationContext)
                } catch (t: Throwable) {
                    Log.w(TAG, "Shell far-end capture unavailable", t)
                    null
                }
            }
            if (shellStream != null) {
                farEndStream = shellStream
                runFarEndCapture(pipeline, shellStream)
                return@launch
            }
            // Fallback: the remote caller must be audible to the handset microphone for
            // the local Pyvo detector and the local voice matcher to analyze the call.
            TelecomCallBridge.forceAnalysisAudio()
            var sourceIndex = 0
            var recorder = MicCaptureController.openAudibleRecorder(
                attachHardwareEffects = false, // Raw audio path: no NoiseSuppressor, no AEC, no AGC
                attachEchoCanceler = false,
                includeCallSources = true
            )
            if (recorder == null) {
                Log.e(TAG, "Unable to initialize AudioRecord in CallProtectionService")
                return@launch
            }
            openedRecorder = recorder
            pipeline.updateAudioSourceLabel(recorder.sourceLabel)
            // Say which route is running, not that something is missing: on this route the
            // microphone is the intended source and it hears the call clearly through the
            // speaker, so there is nothing for the user to fix.
            pipeline.reportCaptureProblem(
                if (lan) {
                    "المسار المباشر مش شغّال دلوقتي، فالتطبيق بيحلل من المايك — خلي المكالمة على السبيكر. لتشغيل المسار المباشر: شاشة الإقران ← «حدّث الاتصال»."
                } else {
                    "مفيش نت/واي فاي، فالتطبيق بيحلل من المايك — خلي المكالمة على السبيكر."
                },
                if (lan) {
                    "The direct route is not available right now, so Aman is analysing the microphone: keep the call on speaker. To restore the direct route: pairing screen, then Refresh connection."
                } else {
                    "No network, so Aman is analysing the microphone: keep the call on speaker."
                }
            )

            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            @Suppress("DEPRECATION")
            val speakerOn = TelecomCallBridge.callState.value.isSpeakerOn || (audioManager?.isSpeakerphoneOn == true)
            pipeline.updateSpeakerState(speakerOn)

            val chunkSamples = MicCaptureController.SAMPLE_RATE * CHUNK_SECONDS // 4.0 seconds = 64,000 samples
            val chunkBuffer = ShortArray(chunkSamples)
            val readFrame = ShortArray(1600) // 100ms frame
            var offset = 0
            var chunkIndex = 0
            var silentChunksInARow = 0
            var switchedSourceOnce = false

            try {
                recorder.recorder.startRecording()
                while (isActive) {
                    val activeRec = recorder ?: break
                    val read = activeRec.recorder.read(readFrame, 0, readFrame.size)
                    if (read > 0) {
                        speechEngine?.feed(readFrame, read)
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = readFrame[i]
                            val n = s / 32768.0
                            sumSq += n * n
                        }
                        val rms = sqrt(sumSq / read).toFloat()
                        pipeline.pushLiveAmplitude((rms * 4.8f).coerceIn(0.06f, 1f))

                        var srcPos = 0
                        while (srcPos < read) {
                            val copyLen = minOf(read - srcPos, chunkSamples - offset)
                            System.arraycopy(readFrame, srcPos, chunkBuffer, offset, copyLen)
                            offset += copyLen
                            srcPos += copyLen

                            if (offset >= chunkSamples) {
                                chunkIndex++
                                val completed = chunkBuffer.copyOf()
                                offset = 0

                                // If first 2 chunks are near-silent digital zeros, try switching AudioSource once
                                val rmsDb = FftMath.computeRmsDb(completed)
                                // Quiet speaker audio is lifted with a plain linear gain (no AGC/compression),
                                // so the spectral shape the detector relies on is preserved.
                                boostQuietChunk(completed, rmsDb)
                                if (rmsDb < -72f) {
                                    silentChunksInARow++
                                } else {
                                    silentChunksInARow = 0
                                }

                                pipeline.submitChunk(
                                    RawAudioChunk(
                                        chunkIndex = chunkIndex,
                                        timestampSec = chunkIndex * CHUNK_SECONDS,
                                        pcm16 = completed,
                                        sampleRate = MicCaptureController.SAMPLE_RATE
                                    )
                                )

                                if (silentChunksInARow >= 2 && !switchedSourceOnce) {
                                    switchedSourceOnce = true
                                    sourceIndex = 1 // Fallback to MIC
                                    Log.w(TAG, "Audio source silent — switching AudioRecord source to fallback #$sourceIndex")
                                    activeRec.releaseSafely()
                                    val nextRec = MicCaptureController.openRecorder(
                                        attachHardwareEffects = false,
                                        attachEchoCanceler = false,
                                        startCandidateIndex = sourceIndex
                                    )
                                    recorder = nextRec
                                    openedRecorder = nextRec
                                    if (nextRec != null) {
                                        pipeline.updateAudioSourceLabel(nextRec.sourceLabel)
                                        nextRec.recorder.startRecording()
                                    } else {
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error during live call chunk capture", e)
            } finally {
                recorder?.releaseSafely()
                openedRecorder = null
            }
        }
    }

    /**
     * Lifts a quiet far-end chunk (speakerphone picked up by the mic) toward a healthy level using one
     * linear gain factor. No compression or limiting: only scales, and never beyond what avoids clipping.
     * Digital silence is left untouched.
     */
    private fun boostQuietChunk(pcm: ShortArray, currentRmsDb: Float) {
        val targetDb = -22f
        val maxGainDb = 30f
        if (currentRmsDb <= -72f || currentRmsDb >= targetDb) return
        var peak = 1
        for (v in pcm) {
            val a = kotlin.math.abs(v.toInt())
            if (a > peak) peak = a
        }
        val wantedGain = Math.pow(10.0, (minOf(targetDb - currentRmsDb, maxGainDb)) / 20.0)
        val peakSafeGain = 30000.0 / peak
        val gain = minOf(wantedGain, peakSafeGain)
        if (gain <= 1.05) return
        for (i in pcm.indices) {
            pcm[i] = (pcm[i] * gain).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private fun observeVerdictForNotification() {
        notificationObserverJob?.cancel()
        val pipeline = resolvePipeline()
        notificationObserverJob = serviceScope.launch {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            pipeline.state.collect { s ->
                if (!s.isActive) return@collect
                val (title, body) = when (s.riskLevel) {
                    RiskLevel.LISTENING -> "أمان يستمع..." to "تحليل أولي (${s.elapsedSec}ث / 20ث)"
                    RiskLevel.SAFE -> "آمن (${s.confidencePercent}%)" to (s.reasonsAr.firstOrNull() ?: "الصوت طبيعي")
                    RiskLevel.SUSPICIOUS -> "مشتبه به (${s.confidencePercent}%)" to (s.reasonsAr.firstOrNull() ?: "تحقق بسؤال أمان")
                    RiskLevel.DANGER -> "خطر محتمل (${s.confidencePercent}%)" to (s.reasonsAr.firstOrNull() ?: "لا تشارك أموالاً أو رموزاً")
                }
                nm.notify(NOTIFICATION_ID, buildNotification(title, body))
            }
        }
    }

    /** Reads clean far-end PCM16 (16 kHz mono) from the privileged helper and feeds the same 5 s chunk pipeline. */
    private suspend fun runFarEndCapture(
        pipeline: LiveCallPipeline,
        stream: com.example.capture.FarEndStream
    ) {
        pipeline.updateAudioSourceLabel("FAR_END ${stream.label}")
        pipeline.clearCaptureProblem()
        pipeline.updateSpeakerState(true)
        var silentFrames = 0
        var warnedNoAudio = false
        var handedToEarpiece = false
        val chunkSamples = MicCaptureController.SAMPLE_RATE * CHUNK_SECONDS
        val chunkBuffer = ShortArray(chunkSamples)
        val frameBytes = ByteArray(1600 * 2)
        var offset = 0
        var chunkIndex = 0
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val input = stream.input
                while (isActive) {
                    var filled = 0
                    while (filled < frameBytes.size) {
                        val n = input.read(frameBytes, filled, frameBytes.size - filled)
                        if (n < 0) {
                            if (captureJob?.isActive == true) {
                                pipeline.reportCaptureProblem(
                                    "انقطع المسار المباشر — أمان بيرجع يحلل من المايك على السبيكر",
                                    "The direct route stopped - Aman falls back to the microphone on speaker"
                                )
                                fallBackToMicrophone()
                            }
                            return@withContext
                        }
                        filled += n
                    }
                    var sumSq = 0.0
                    val frameShorts = ShortArray(1600)
                    for (i in 0 until 1600) {
                        val s = ((frameBytes[2 * i + 1].toInt() shl 8) or (frameBytes[2 * i].toInt() and 0xFF)).toShort()
                        frameShorts[i] = s
                        chunkBuffer[offset++] = s
                        val norm = s / 32768.0
                        sumSq += norm * norm
                        if (offset >= chunkSamples) {
                            val completed = chunkBuffer.copyOf()
                            offset = 0
                            pipeline.submitChunk(
                                RawAudioChunk(
                                    chunkIndex = chunkIndex,
                                    timestampSec = chunkIndex * CHUNK_SECONDS,
                                    pcm16 = completed
                                )
                            )
                            chunkIndex++
                        }
                    }
                    speechEngine?.feed(frameShorts, frameShorts.size)
                    val rms = sqrt(sumSq / 1600).toFloat()
                    pipeline.pushLiveAmplitude((rms * 4.8f).coerceIn(0.06f, 1f))
                    if (rms >= 0.004f && !handedToEarpiece) {
                        // The downlink is arriving, so the speakerphone is no longer needed.
                        handedToEarpiece = true
                        TelecomCallBridge.useDirectRouteWithoutSpeaker()
                    }
                    if (rms < 0.004f) silentFrames++ else silentFrames = 0
                    if (!warnedNoAudio && silentFrames >= 100) {
                        warnedNoAudio = true
                        pipeline.reportCaptureProblem(
                            "مفيش صوت واصل من المكالمة — اتأكد إن الاتصال المباشر لسه شغّال",
                            "No call audio is arriving - check that the direct connection is still alive"
                        )
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Far-end capture ended: ${t.message}")
            if (captureJob?.isActive == true) {
                pipeline.reportCaptureProblem(
                    "انقطع المسار المباشر — أمان بيرجع يحلل من المايك على السبيكر",
                    "The direct route stopped - Aman falls back to the microphone on speaker"
                )
                fallBackToMicrophone()
            }
        } finally {
            stream.close()
        }
    }

    /**
     * Live call-context analysis: an on-device Arabic recogniser turns the call audio into
     * text, watched keywords alert the moment they are said, and (only if the user turned it
     * on and pasted their own key) Gemini reads the text for a second opinion.
     */
    private suspend fun startCallContextWatchers(pipeline: LiveCallPipeline) {
        if (speechEngine != null) return
        val settings = runCatching {
            AmanGraph.get(applicationContext).settingsRepo.settingsFlow.first()
        }.getOrNull() ?: return
        if (!settings.keywordWatchEnabled && !settings.aiContextAnalysisEnabled) return
        val modelReady = com.example.speech.SpeechModelStore.isReady(applicationContext) ||
            com.example.speech.SpeechModelStore.ensureInstalled(applicationContext)
        if (!modelReady) {
            pipeline.reportCaptureProblem(
                "تنبيه الكلمات محتاج موديل الكلام العربي — نزّله من الإعدادات مرة واحدة",
                "Keyword alerts need the Arabic speech model - download it once from Settings"
            )
            return
        }
        val engine = com.example.speech.LiveSpeechEngine(
            context = applicationContext,
            keywords = settings.keywords,
            onPartial = { pipeline.updateTranscript(it) },
            onKeyword = { keyword ->
                pipeline.reportKeywordHit(keyword)
                notifyKeyword(keyword)
            },
            onText = { text -> latestTranscript = text }
        )
        speechEngine = engine
        engine.start()
        if (settings.aiContextAnalysisEnabled && settings.geminiApiKey.isNotBlank()) {
            aiJob?.cancel()
            aiJob = serviceScope.launch {
                while (isActive) {
                    delay(AI_ANALYSIS_INTERVAL_MS)
                    val text = latestTranscript
                    if (text.length < 40) continue
                    val verdict = com.example.ai.GeminiRiskAnalyzer
                        .analyze(settings.geminiApiKey, text)
                        .getOrNull() ?: continue
                    pipeline.setAiContextRisk(verdict.risk, verdict.reason)
                    if (verdict.risk == "high") notifyKeyword("تحليل الـAI")
                }
            }
        }
    }

    private fun stopCallContextWatchers() {
        aiJob?.cancel()
        aiJob = null
        speechEngine?.stop()
        speechEngine = null
        latestTranscript = ""
    }

    private fun notifyKeyword(keyword: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (nm.getNotificationChannel(KEYWORD_CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            KEYWORD_CHANNEL_ID,
                            "تنبيه كلمات المكالمة",
                            NotificationManager.IMPORTANCE_HIGH
                        ).apply {
                            description = "تنبيه فوري لما كلمة حساسة تتقال في المكالمة"
                            enableVibration(true)
                        }
                    )
                }
            }
            val notification = buildNotification(
                title = "أمان: كلمة حساسة في المكالمة",
                body = "«$keyword» اتقالت دلوقتي — خد بالك، ده أسلوب نصب شائع"
            )
            nm.notify(KEYWORD_NOTIFICATION_ID, notification)
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 120, 80, 200), -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(longArrayOf(0, 120, 80, 200), -1)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "keyword notification failed: ${t.javaClass.simpleName}")
        }
    }

    /**
     * A dead direct stream must not end the protection: the microphone route takes over for
     * the rest of the call, once.
     */
    private fun fallBackToMicrophone() {
        if (micFallbackDone) return
        micFallbackDone = true
        TelecomCallBridge.clearDirectRoute()
        TelecomCallBridge.forceAnalysisAudio()
        serviceScope.launch {
            // Let the dead stream's own coroutine finish before the microphone job starts.
            delay(500)
            startContinuousChunkCapture(forceMic = true)
        }
    }

    private fun stopCaptureAndSelf() {
        stopCallContextWatchers()
        TelecomCallBridge.clearDirectRoute()
        micFallbackDone = false
        captureJob?.cancel()
        notificationObserverJob?.cancel()
        openedRecorder?.releaseSafely()
        openedRecorder = null
        farEndStream?.close()
        farEndStream = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        openedRecorder?.releaseSafely()
        farEndStream?.close()
        farEndStream = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "حماية المكالمات المباشرة — أمان",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "إشعار مستمر أثناء تحليل المكالمة"
                setSound(null, null)
                enableVibration(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, body: String): Notification {
        val targetClass = if (TelecomCallBridge.callState.value.hasCall) {
            InCallActivity::class.java
        } else {
            MainActivity::class.java
        }
        val openIntent = Intent(this, targetClass).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
