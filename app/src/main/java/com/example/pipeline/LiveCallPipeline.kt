package com.example.pipeline

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.example.audio.FftMath
import com.example.data.CallRecordDao
import com.example.data.CallRecordEntity
import com.example.ml.AntiSpoofRollingTracker
import com.example.ml.AntiSpoofConfig
import com.example.ml.AudioDenoiser
import com.example.ml.PyvoConfig
import com.example.ml.PyvoDetector
import com.example.ml.PyvoResult
import com.example.ml.PyvoStatus
import com.example.ml.PyvoVerdict
import com.example.ml.SpeakerVerifier
import com.example.model.AmanSettings
import com.example.model.HighestRiskMoment
import com.example.model.LiveCallUiState
import com.example.model.LiveNote
import com.example.model.RiskLevel
import com.example.model.SensitivityLevel
import com.example.model.VoiceprintProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val TAG = "LiveCallPipeline"

/** Length of one analysis step. The call is scored every CHUNK_SECONDS for its whole duration. */
const val CHUNK_SECONDS = 4

data class RawAudioChunk(
    val chunkIndex: Int,
    val timestampSec: Int,
    val pcm16: ShortArray,
    val sampleRate: Int = 16000
)

/**
 * Real-time live call voice-clone analysis pipeline, fully on-device:
 * - Receives consecutive [CHUNK_SECONDS]-second audio chunks for the whole call (4s, 8s, 12s, ...),
 *   so the user sees a fresh result every 4 seconds, not only for the first seconds.
 * - Each step scores the latest 64,600-sample window with the local Pyvo 1.7 model
 *   (speech gate first; silence / noise never get a verdict).
 * - Keeps the denoiser + voiceprint matching against the enrolled contact as a second signal.
 * - Persists final verdict, highest risk moment, and timeline notes into Room.
 * No call audio leaves the phone.
 */
class LiveCallPipeline(
    private val context: Context,
    private val denoiser: AudioDenoiser,
    private val verifier: SpeakerVerifier,
    private val pyvo: PyvoDetector,
    private val callRecordDao: CallRecordDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(
        LiveCallUiState(
            activeDenoiserEngine = denoiser.engineName,
            activeVerifierEngine = verifier.engineName,
            activeAntiSpoofEngine = pyvo.engineName,
            antiSpoofModelLoaded = pyvo.isModelLoaded
        )
    )
    val state: StateFlow<LiveCallUiState> = _state.asStateFlow()

    private var chunkChannel: Channel<RawAudioChunk>? = null
    private var workerJob: Job? = null
    private var timerJob: Job? = null

    private var enrolledVoiceprint: VoiceprintProfile? = null
    private var currentSettings: AmanSettings = AmanSettings()
    private var sessionStartTimeMs: Long = 0L

    // Rolling windows (last 6 steps = 24 seconds)
    private val rollingSimilarity = ArrayDeque<Float>()
    private val recentPyvo = ArrayDeque<PyvoResult>()           // valid (speech) windows only
    private val rollingScore = AntiSpoofRollingTracker(6)       // human-score space, for the UI
    private var validWindowCount: Int = 0
    private var silentStreakCount: Int = 0
    private var isFarEndCapture: Boolean = false
    private var captureNoticeAr: String? = null
    private var captureNoticeEn: String? = null
    private var previousRevealedVerdict: RiskLevel = RiskLevel.LISTENING
    private var previousSimilarityAvg: Int? = null
    private var previousWindowVerdict: PyvoVerdict? = null
    private var highestRiskMoment: HighestRiskMoment? = null
    private var noteCounter = 0

    fun updateSettings(settings: AmanSettings) {
        currentSettings = settings
        AntiSpoofConfig.calibratedThreshold = settings.antiSpoofThreshold
        _state.update {
            it.copy(
                antiSpoofThreshold = settings.antiSpoofThreshold,
                activeAntiSpoofEngine = pyvo.engineName,
                antiSpoofModelLoaded = pyvo.isModelLoaded
            )
        }
    }

    fun updateSpeakerState(isSpeakerOn: Boolean) {
        _state.update { it.copy(isSpeakerOn = isSpeakerOn) }
    }

    fun updateAudioSourceLabel(label: String) {
        isFarEndCapture = label.startsWith("FAR_END")
        _state.update { it.copy(audioSourceLabel = label) }
    }

    /**
     * Surfaces a capture problem in the live call UI. The far-end path must never fail
     * quietly and leave the user thinking the call is being analyzed.
     */
    fun reportCaptureProblem(reasonAr: String, reasonEn: String) {
        captureNoticeAr = reasonAr
        captureNoticeEn = reasonEn
        _state.update { it.copy(warningBannerAr = reasonAr, warningBannerEn = reasonEn) }
    }

    /** Live text of what the other side is saying, as the recogniser hears it. */
    fun updateTranscript(text: String) {
        _state.update { it.copy(liveTranscript = text) }
    }

    /**
     * A watched word was just said. This is the moment the whole feature exists for, so it
     * lands as a loud banner and a timeline note instead of waiting for the next verdict.
     */
    fun reportKeywordHit(keyword: String) {
        val ar = "كلمة حساسة في المكالمة: «$keyword» — خد بالك، ده أسلوب نصب شائع"
        val en = "Sensitive word in this call: \"$keyword\" - a common scam pattern"
        _state.update { state ->
            state.copy(
                keywordHit = keyword,
                warningBannerAr = ar,
                warningBannerEn = en,
                notes = state.notes + LiveNote(
                    id = "kw_${++noteCounter}",
                    timestampSec = state.elapsedSec,
                    textAr = ar,
                    textEn = en,
                    severity = RiskLevel.DANGER
                )
            )
        }
    }

    /** Result of the optional Gemini read of the transcript. */
    fun setAiContextRisk(risk: String, reason: String) {
        _state.update {
            it.copy(
                aiContextRisk = risk,
                aiContextReason = reason,
                warningBannerAr = if (risk == "high") "تحليل الـAI: المكالمة دي شكلها نصب — $reason" else it.warningBannerAr,
                warningBannerEn = if (risk == "high") "AI read of this call: likely a scam - $reason" else it.warningBannerEn
            )
        }
    }

    fun clearCaptureProblem() {
        captureNoticeAr = null
        captureNoticeEn = null
    }

    fun pushLiveAmplitude(normalizedAmp: Float) {
        _state.update { s ->
            if (!s.isActive) return@update s
            val next = s.liveAmplitudes.drop(1) + normalizedAmp.coerceIn(0.05f, 1f)
            s.copy(liveAmplitudes = next)
        }
    }

    fun startSession(
        contactName: String,
        phoneNumber: String,
        voiceprint: VoiceprintProfile?,
        isDemo: Boolean,
        settings: AmanSettings
    ) {
        stopJobsOnly()
        currentSettings = settings
        AntiSpoofConfig.calibratedThreshold = settings.antiSpoofThreshold
        enrolledVoiceprint = voiceprint
        sessionStartTimeMs = System.currentTimeMillis()
        rollingSimilarity.clear()
        recentPyvo.clear()
        rollingScore.clear()
        validWindowCount = 0
        previousWindowVerdict = null
        pyvo.resetSession()
        silentStreakCount = 0
        isFarEndCapture = false
        captureNoticeAr = null
        captureNoticeEn = null
        previousRevealedVerdict = RiskLevel.LISTENING
        previousSimilarityAvg = null
        highestRiskMoment = null
        noteCounter = 0

        _state.value = LiveCallUiState(
            isActive = true,
            isDemo = isDemo,
            contactName = contactName.ifBlank { phoneNumber.ifBlank { "مكالمة نشطة" } },
            phoneNumber = phoneNumber,
            hasEnrolledVoiceprint = voiceprint != null,
            elapsedSec = 0,
            warmupProgress = 0f,
            verdictRevealed = false,
            aiAnalyzing = true,
            riskLevel = RiskLevel.LISTENING,
            activeDenoiserEngine = denoiser.engineName,
            activeVerifierEngine = verifier.engineName,
            activeAntiSpoofEngine = pyvo.engineName,
            antiSpoofModelLoaded = pyvo.isModelLoaded,
            antiSpoofRollingScore = null,
            antiSpoofThreshold = settings.antiSpoofThreshold,
            antiSpoofIndicatorPercent = null
        )

        val channel = Channel<RawAudioChunk>(capacity = Channel.UNLIMITED)
        chunkChannel = channel

        timerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                _state.update { s ->
                    if (!s.isActive) return@update s
                    val nextElapsed = s.elapsedSec + 1
                    val progress = (nextElapsed / CHUNK_SECONDS.toFloat()).coerceIn(0f, 1f)
                    val shouldReveal = s.verdictRevealed || s.chunksProcessed >= 1
                    s.copy(
                        elapsedSec = nextElapsed,
                        warmupProgress = progress,
                        verdictRevealed = shouldReveal
                    )
                }
            }
        }

        workerJob = scope.launch {
            for (chunk in channel) {
                // Keep live analysis fresh: if processing backed up > 3 chunks, skip stale ones
                val queued = _state.value.chunksQueued
                if (queued > 3) {
                    Log.w(TAG, "Skipping stale chunk #${chunk.chunkIndex} (queue=$queued) to keep live sync")
                    _state.update { it.copy(chunksQueued = (it.chunksQueued - 1).coerceAtLeast(0)) }
                    continue
                }
                try {
                    processChunk(chunk)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Chunk #${chunk.chunkIndex} processing error; continuing", e)
                } finally {
                    _state.update { it.copy(chunksQueued = (it.chunksQueued - 1).coerceAtLeast(0)) }
                }
            }
        }
    }

    fun submitChunk(chunk: RawAudioChunk) {
        val ch = chunkChannel ?: return
        _state.update { it.copy(chunksQueued = it.chunksQueued + 1) }
        ch.trySend(chunk)
    }

    suspend fun stopSessionAndSave(): CallRecordEntity? {
        val snapshot = _state.value
        stopJobsOnly()
        _state.update { it.copy(isActive = false) }

        if (!snapshot.isActive && snapshot.elapsedSec < 2) return null

        val finalVerdict = if (snapshot.verdictRevealed) snapshot.riskLevel else RiskLevel.SAFE
        val finalConfidence = if (snapshot.verdictRevealed) snapshot.confidencePercent else 45

        val entity = CallRecordEntity(
            contactName = snapshot.contactName.ifBlank { snapshot.phoneNumber.ifBlank { "غير معروف" } },
            phoneNumber = snapshot.phoneNumber,
            isDemo = snapshot.isDemo,
            startedAt = if (sessionStartTimeMs > 0) sessionStartTimeMs else System.currentTimeMillis(),
            durationSec = snapshot.elapsedSec.coerceAtLeast(snapshot.chunksProcessed * CHUNK_SECONDS),
            finalVerdict = finalVerdict.name,
            finalConfidence = finalConfidence,
            speakerSimilarity = snapshot.speakerSimilarityPercent,
            syntheticPercent = snapshot.syntheticPercent,
            scamPercent = snapshot.scamPercent,
            highestRiskTimestampSec = highestRiskMoment?.timestampSec,
            highestRiskScore = highestRiskMoment?.riskScore,
            highestRiskVerdict = highestRiskMoment?.verdict?.name,
            highestRiskReasonAr = highestRiskMoment?.reasonAr,
            highestRiskReasonEn = highestRiskMoment?.reasonEn,
            reasonsArJson = CallRecordEntity.stringListToJson(snapshot.reasonsAr),
            reasonsEnJson = CallRecordEntity.stringListToJson(snapshot.reasonsEn),
            timelineNotesJson = LiveNote.listToJson(snapshot.notes)
        )
        callRecordDao.insert(entity)
        return entity
    }

    private fun stopJobsOnly() {
        timerJob?.cancel()
        timerJob = null
        chunkChannel?.close()
        chunkChannel = null
        workerJob?.cancel()
        workerJob = null
    }

    private suspend fun processChunk(chunk: RawAudioChunk) {
        // 1. Raw signal level (detect silenced mic / speaker off). Pyvo also gates silence itself.
        val rawRmsDb = FftMath.computeRmsDb(chunk.pcm16)
        // The detector keeps its own rolling 64,600-sample buffer, so it always sees every chunk.
        val pyvoRes = pyvo.analyzeLiveChunk(chunk.pcm16)

        if (rawRmsDb < -72f) {
            silentStreakCount++
            if (silentStreakCount >= 2) {
                _state.update {
                    it.copy(
                        chunksProcessed = it.chunksProcessed + 1,
                        warningBannerAr = if (isFarEndCapture) {
                            "مفيش صوت واصل من المكالمة على المسار المباشر — اتأكد إن الاتصال لسه شغّال من شاشة الإقران"
                        } else {
                            "مفيش صوت واصل للمايك دلوقتي — خلي المكالمة على السبيكر والصوت مفتوح"
                        },
                        warningBannerEn = if (isFarEndCapture) {
                            "No call audio is arriving on the direct route - check the pairing screen that the link is still up"
                        } else {
                            "No audio is reaching the microphone - keep the call on speaker with the volume up"
                        }
                    )
                }
            } else {
                _state.update { it.copy(chunksProcessed = it.chunksProcessed + 1) }
            }
            return
        }
        silentStreakCount = 0

        // 2. Denoised copy only for the voiceprint (speaker similarity to the enrolled contact)
        val denoisedPcm = denoiser.denoise(chunk.pcm16, chunk.sampleRate)
        val probeProfile = verifier.extractVoiceprint(denoisedPcm, chunk.sampleRate)

        val noisyWarningAr: String?
        val noisyWarningEn: String?
        if (probeProfile.snrEstimateDb < 4.0f && probeProfile.voicedDurationSec < 0.7f) {
            noisyWarningAr = "ضوضاء مرتفعة حولك — قد تقل دقة التحليل مؤقتاً"
            noisyWarningEn = "High background noise — estimate accuracy may be reduced"
        } else {
            noisyWarningAr = null
            noisyWarningEn = null
        }

        // 3. Pyvo result for this 4s step
        var modelBannerAr: String? = null
        var modelBannerEn: String? = null
        val generatedNotes = mutableListOf<LiveNote>()
        val newReasonsAr = mutableListOf<String>()
        val newReasonsEn = mutableListOf<String>()

        when (pyvoRes.status) {
            PyvoStatus.OK -> {
                validWindowCount++
                pushRollingResult(pyvoRes)
                rollingScore.addScore(PyvoConfig.humanScore(pyvoRes.pSynth ?: 0.5f))
                val pct = ((pyvoRes.pSynth ?: 0f) * 100f).roundToInt()
                val v = pyvoRes.verdict
                if (v != previousWindowVerdict) {
                    when (v) {
                        PyvoVerdict.AI_GENERATED -> generatedNotes.add(
                            LiveNote(
                                id = "note_${++noteCounter}",
                                timestampSec = chunk.timestampSec,
                                textAr = "الصوت بدا مُصنَّعاً في الثواني الأخيرة ($pct%)",
                                textEn = "Voice sounded synthetic in the last seconds ($pct%)",
                                severity = RiskLevel.SUSPICIOUS
                            )
                        )
                        PyvoVerdict.HUMAN_REAL -> if (previousWindowVerdict == PyvoVerdict.AI_GENERATED) {
                            generatedNotes.add(
                                LiveNote(
                                    id = "note_${++noteCounter}",
                                    timestampSec = chunk.timestampSec,
                                    textAr = "الصوت رجع يبان طبيعي",
                                    textEn = "Voice sounds natural again",
                                    severity = RiskLevel.SAFE
                                )
                            )
                        }
                        else -> {}
                    }
                    previousWindowVerdict = v
                }
            }
            PyvoStatus.NO_SPEECH -> { /* silence / noise / music: no verdict this step, keep the previous one */ }
            PyvoStatus.MODEL_NOT_LOADED -> {
                modelBannerAr = "نموذج كشف الصوت المُصنَّع غير موجود على الجهاز — التحليل متوقف"
                modelBannerEn = "The synthetic-voice model is missing on this device - analysis is off"
            }
            PyvoStatus.ERROR -> {
                modelBannerAr = "تعذّر تشغيل نموذج الكشف على هذا المقطع"
                modelBannerEn = "The detector failed on this clip"
            }
        }

        // 4. Speaker verification (rolling 6-step average)
        val enrolled = enrolledVoiceprint
        var currentSimilarityAvg: Int? = null
        if (enrolled != null && probeProfile.voicedDurationSec >= 0.4f) {
            val match = verifier.compareVoiceprints(enrolled, probeProfile)
            pushRolling(rollingSimilarity, match.similarityPercent.toFloat(), maxSize = 6)
            currentSimilarityAvg = rollingSimilarity.average().roundToInt().coerceIn(5, 96)
        } else if (rollingSimilarity.isNotEmpty()) {
            currentSimilarityAvg = rollingSimilarity.average().roundToInt().coerceIn(5, 96)
        }

        if (currentSimilarityAvg != null && chunk.timestampSec >= 20) {
            val prev = previousSimilarityAvg
            if (prev != null && currentSimilarityAvg - prev >= 12) {
                generatedNotes.add(
                    LiveNote(
                        id = "note_${++noteCounter}",
                        timestampSec = chunk.timestampSec,
                        textAr = "تحسّن تطابق الصوت ($currentSimilarityAvg%)",
                        textEn = "Voice match improved ($currentSimilarityAvg%)",
                        severity = RiskLevel.SAFE
                    )
                )
            } else if (prev != null && prev - currentSimilarityAvg >= 14 && currentSimilarityAvg < 52) {
                generatedNotes.add(
                    LiveNote(
                        id = "note_${++noteCounter}",
                        timestampSec = chunk.timestampSec,
                        textAr = "انخفاض تطابق الصوت مع البصمة ($currentSimilarityAvg%)",
                        textEn = "Voice similarity dropped ($currentSimilarityAvg%)",
                        severity = RiskLevel.SUSPICIOUS
                    )
                )
            }
            previousSimilarityAvg = currentSimilarityAvg
        }

        // 5. Verdict from Pyvo (+ speaker mismatch as a second signal)
        val haveWindows = recentPyvo.isNotEmpty()
        val avgIndicator = if (haveWindows) weightedRecentIndicator() else 0f
        val latest = recentPyvo.lastOrNull()
        val latestIsAi = latest?.verdict == PyvoVerdict.AI_GENERATED
        val last3 = recentPyvo.toList().takeLast(3)
        val aiInLast3 = last3.count { it.verdict == PyvoVerdict.AI_GENERATED }
        val sustainedAi = aiInLast3 >= 2
        val speakerMismatch = currentSimilarityAvg != null && currentSimilarityAvg < 55
        val speakerFar = currentSimilarityAvg != null && currentSimilarityAvg < 44

        val computedVerdict = when {
            !haveWindows -> RiskLevel.LISTENING
            sustainedAi || (latestIsAi && speakerMismatch) -> RiskLevel.DANGER
            latestIsAi || avgIndicator >= when (currentSettings.sensitivity) {
                SensitivityLevel.LOW -> 0.52f
                SensitivityLevel.BALANCED -> 0.45f
                SensitivityLevel.HIGH -> 0.38f
            } || speakerFar -> RiskLevel.SUSPICIOUS
            else -> RiskLevel.SAFE
        }

        val fusedRisk = when {
            !haveWindows -> 0f
            speakerMismatch && currentSimilarityAvg != null ->
                (0.65f * avgIndicator + 0.35f * ((100 - currentSimilarityAvg) / 100f)).coerceIn(0f, 0.95f)
            else -> avgIndicator.coerceIn(0f, 0.95f)
        }

        val support = (validWindowCount / 3f).coerceIn(0.55f, 1f)
        val confidence = if (!haveWindows) 45 else {
            val base = when (computedVerdict) {
                RiskLevel.DANGER, RiskLevel.SUSPICIOUS -> (latest?.pSynth ?: avgIndicator) * 100f
                else -> (1f - (latest?.pSynth ?: avgIndicator)) * 100f
            }
            (base * support).roundToInt().coerceIn(45, 95)
        }

        val contactLabel = _state.value.contactName
        val latestPct = ((latest?.pSynth ?: 0f) * 100f).roundToInt()
        val combinedReasonsAr = buildList {
            if (latestIsAi) add("كاشف الصوت رصد مؤشرات صوت مُصنَّع ($latestPct%)")
            if (sustainedAi) add("تكرّر الإنذار في أكثر من فترة متتالية")
            if (currentSimilarityAvg != null && currentSimilarityAvg < 52) {
                add("تشابه الصوت مع $contactLabel منخفض ($currentSimilarityAvg%)")
            } else if (currentSimilarityAvg != null && currentSimilarityAvg >= 70 && computedVerdict == RiskLevel.SAFE) {
                add("تطابق الصوت مع $contactLabel طبيعي ($currentSimilarityAvg%)")
            }
            addAll(newReasonsAr)
            if (isEmpty() && computedVerdict == RiskLevel.SAFE) add("النبرة وإيقاع الكلام طبيعيان")
        }.distinct().take(3)

        val combinedReasonsEn = buildList {
            if (latestIsAi) add("Detector found synthetic-voice cues ($latestPct%)")
            if (sustainedAi) add("The alert repeated over consecutive intervals")
            if (currentSimilarityAvg != null && currentSimilarityAvg < 52) {
                add("Low voice match to $contactLabel ($currentSimilarityAvg%)")
            } else if (currentSimilarityAvg != null && currentSimilarityAvg >= 70 && computedVerdict == RiskLevel.SAFE) {
                add("Voice matches $contactLabel ($currentSimilarityAvg%)")
            }
            addAll(newReasonsEn)
            if (isEmpty() && computedVerdict == RiskLevel.SAFE) add("Voice cadence and prosody sound natural")
        }.distinct().take(3)

        val currentHighest = highestRiskMoment
        if (haveWindows && (currentHighest == null || fusedRisk > currentHighest.riskScore)) {
            highestRiskMoment = HighestRiskMoment(
                timestampSec = chunk.timestampSec,
                riskScore = fusedRisk,
                verdict = computedVerdict,
                reasonAr = combinedReasonsAr.firstOrNull() ?: "تقييم المكالمة",
                reasonEn = combinedReasonsEn.firstOrNull() ?: "Peak call risk estimate"
            )
        }

        // Reveal from the first step that had speech; until then the UI shows "listening"
        val shouldReveal = _state.value.verdictRevealed || haveWindows
        val effectiveVerdict = if (shouldReveal) computedVerdict else RiskLevel.LISTENING

        var escalated = false
        if (shouldReveal && previousRevealedVerdict != RiskLevel.LISTENING &&
            effectiveVerdict.severityRank > previousRevealedVerdict.severityRank
        ) {
            escalated = true
            triggerRiskVibration(effectiveVerdict)
        } else if (shouldReveal && previousRevealedVerdict == RiskLevel.LISTENING &&
            effectiveVerdict.severityRank >= RiskLevel.SUSPICIOUS.severityRank
        ) {
            escalated = true
            triggerRiskVibration(effectiveVerdict)
        }
        if (shouldReveal) previousRevealedVerdict = effectiveVerdict

        val rollingDetectorScore = rollingScore.averageScore()

        _state.update { s ->
            val updatedNotes = if (currentSettings.liveNotesEnabled && generatedNotes.isNotEmpty()) {
                (s.notes + generatedNotes).takeLast(30)
            } else {
                s.notes
            }
            s.copy(
                elapsedSec = maxOf(s.elapsedSec, chunk.timestampSec),
                warmupProgress = if (shouldReveal) 1f else (maxOf(s.elapsedSec, chunk.timestampSec) / 12f).coerceIn(0f, 1f),
                verdictRevealed = shouldReveal,
                riskLevel = effectiveVerdict,
                confidencePercent = confidence,
                speakerSimilarityPercent = currentSimilarityAvg,
                syntheticPercent = if (haveWindows) (avgIndicator * 100f).roundToInt().coerceIn(2, 95) else s.syntheticPercent,
                scamPercent = 0,
                reasonsAr = combinedReasonsAr,
                reasonsEn = combinedReasonsEn,
                notes = updatedNotes,
                warningBannerAr = captureNoticeAr ?: (noisyWarningAr ?: modelBannerAr),
                warningBannerEn = captureNoticeEn ?: (noisyWarningEn ?: modelBannerEn),
                chunksProcessed = s.chunksProcessed + 1,
                aiAnalyzing = pyvo.isModelLoaded,
                aiUnavailableNotice = !pyvo.isModelLoaded,
                activeAntiSpoofEngine = pyvo.engineName,
                antiSpoofModelLoaded = pyvo.isModelLoaded,
                antiSpoofRollingScore = rollingDetectorScore,
                antiSpoofIndicatorPercent = latest?.pSynth?.let { (it * 100f).roundToInt().coerceIn(1, 99) },
                escalationTriggerCount = if (escalated) s.escalationTriggerCount + 1 else s.escalationTriggerCount,
                highestRiskMoment = highestRiskMoment,
                rollingSummary = ""
            )
        }
    }

    private fun pushRollingResult(r: PyvoResult) {
        if (recentPyvo.size >= 6) recentPyvo.removeFirst()
        recentPyvo.addLast(r)
    }

    /** Newer windows weigh more (24 s rolling window). */
    private fun weightedRecentIndicator(): Float {
        var sum = 0f
        var wsum = 0f
        recentPyvo.forEachIndexed { idx, r ->
            val w = 1f + idx * 0.35f
            sum += PyvoConfig.indicatorFromScore(r.pSynth ?: 0f) * w
            wsum += w
        }
        return if (wsum > 0f) sum / wsum else 0f
    }

    private fun pushRolling(queue: ArrayDeque<Float>, value: Float, maxSize: Int) {
        if (queue.size >= maxSize) queue.removeFirst()
        queue.addLast(value)
    }

    private fun triggerRiskVibration(verdict: RiskLevel) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            val pattern = if (verdict == RiskLevel.DANGER) {
                longArrayOf(0, 220, 120, 260, 120, 320)
            } else {
                longArrayOf(0, 180, 140, 180)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, -1)
            }
        } catch (_: Exception) {
        }
    }
}
