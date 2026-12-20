package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.adb.AdbLinkState
import com.example.adb.AdbStatus
import com.example.model.AmanSettings
import com.example.model.AppDesignDirection
import com.example.model.AppLanguage
import com.example.model.DeviceContact
import com.example.model.HighestRiskMoment
import com.example.model.LiveCallUiState
import com.example.model.LiveNote
import com.example.model.RiskLevel
import com.example.model.SimSelectionMode
import com.example.model.ThemeMode
import com.example.service.SimAccountOption
import com.example.ui.LiquidGlassBottomNavBar
import com.example.ui.MainTab
import com.example.ui.components.LiquidAuroraBackground
import com.example.ui.screens.ActiveCallScreen
import com.example.ui.screens.AdbPairingScreen
import com.example.ui.screens.KeypadScreen
import com.example.ui.theme.AmanTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the real Aman screens in each flat design direction and writes PNGs.
 *
 * This is not a mockup: it composes KeypadScreen and ActiveCallScreen, the same composables
 * the app shows on a phone, inside AmanTheme with the direction under test, and draws the
 * activity's window into a bitmap. Run with:
 *
 *   gradle :app:testDebugUnitTest --tests 'com.example.DesignDirectionScreenshotsTest'
 *
 * The PNGs land in /downloads/aman-shots/.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DesignDirectionScreenshotsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File("/downloads/aman-shots")

    private val contact = DeviceContact(
        contactKey = "1",
        displayName = "محمد عبد الله",
        phoneNumber = "01098765432",
        normalizedPhone = "201098765432",
        isProtected = true,
        hasVoiceprint = true
    )

    private val simAccounts = listOf(
        SimAccountOption(label = "SIM 1", carrierName = "Vodafone", slotNumber = 1),
        SimAccountOption(label = "SIM 2", carrierName = "Orange", slotNumber = 2)
    )

    private val dangerCall = LiveCallUiState(
        isActive = true,
        contactName = "محمد عبد الله",
        phoneNumber = "01098765432",
        hasEnrolledVoiceprint = true,
        elapsedSec = 47,
        warmupProgress = 1f,
        verdictRevealed = true,
        riskLevel = RiskLevel.DANGER,
        confidencePercent = 93,
        speakerSimilarityPercent = 18,
        syntheticPercent = 93,
        scamPercent = 71,
        reasonsAr = listOf(
            "الصوت مطابق لنمط صوت متولّد",
            "تشابه الصوت مع البصمة المسجّلة ضعيف"
        ),
        reasonsEn = listOf(
            "Voice matches a generated-speech pattern",
            "Weak match against the enrolled voiceprint"
        ),
        notes = listOf(
            LiveNote("1", 12, "طالب بتحويل فلوس بسرعة", "Asked for a fast transfer", RiskLevel.SUSPICIOUS),
            LiveNote("2", 31, "الصوت بدأ يبان متولّد", "Voice started scoring as synthetic", RiskLevel.DANGER)
        ),
        liveAmplitudes = List(28) { i -> 0.25f + 0.6f * kotlin.math.abs(kotlin.math.sin(i * 0.7)).toFloat() },
        isSpeakerOn = true,
        audioSourceLabel = "ROOT_VOICE_DOWNLINK",
        chunksProcessed = 11,
        aiAnalyzing = false,
        antiSpoofModelLoaded = true,
        antiSpoofRollingScore = 0.941f,
        antiSpoofThreshold = 0.9138f,
        antiSpoofIndicatorPercent = 94,
        escalationTriggerCount = 2,
        highestRiskMoment = HighestRiskMoment(31, 0.94f, RiskLevel.DANGER, "الصوت متولّد", "Voice is generated"),
        rollingSummary = "3 من آخر 4 نوافذ متولّدة"
    )

    @Composable
    private fun HomeScreen(direction: AppDesignDirection) {
        AmanTheme(themeMode = ThemeMode.DARK, language = AppLanguage.AR, direction = direction) {
            LiquidAuroraBackground {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBars)
                ) {
                    KeypadScreen(
                        number = "01098765432",
                        matchedContact = contact,
                        settings = AmanSettings(firstRunBannerDismissed = true),
                        liveCallState = LiveCallUiState(),
                        isDefaultDialer = true,
                        simAccounts = simAccounts,
                        simSelectionMode = SimSelectionMode.ASK_EVERY_TIME,
                        onSelectSimMode = {},
                        onRefreshDefaultDialer = {},
                        onDigitClick = {},
                        onBackspace = {},
                        onClearNumber = {},
                        onPlaceCall = {},
                        onStartLiveMonitor = {},
                        onOpenActiveCall = {},
                        onOpenDemoMode = {},
                        onOpenMicTest = {},
                        onDismissFirstRunBanner = {}
                    )
                    LiquidGlassBottomNavBar(
                        currentTab = MainTab.KEYPAD,
                        onSelectTab = {},
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                    )
                }
            }
        }
    }

    @Composable
    private fun CallScreen(direction: AppDesignDirection) {
        AmanTheme(themeMode = ThemeMode.DARK, language = AppLanguage.AR, direction = direction) {
            LiquidAuroraBackground(accentOverride = null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBars)
                ) {
                    ActiveCallScreen(
                        state = dangerCall,
                        familySafeWord = "الشمس",
                        liveNotesEnabled = true,
                        onToggleSpeaker = {},
                        onEndAndSave = {},
                        onCallBackSavedNumber = {},
                        onMinimize = {},
                        modifier = Modifier.navigationBarsPadding()
                    )
                }
            }
        }
    }

    private fun capture(name: String, content: @Composable () -> Unit) {
        rule.setContent { content() }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(1_500)
        val activity = rule.activity
        val view = activity.window.decorView
        val metrics = activity.resources.displayMetrics
        val width = view.width.takeIf { it > 0 } ?: metrics.widthPixels
        val height = view.height.takeIf { it > 0 } ?: metrics.heightPixels
        if (view.width != width || view.height != height) {
            view.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, width, height)
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        outDir.mkdirs()
        FileOutputStream(File(outDir, "$name.png")).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        println("WROTE ${File(outDir, "$name.png").absolutePath} ${width}x${height}")
    }

    @Test
    fun measureHome() = capture("measure-home") { HomeScreen(AppDesignDirection.MEASURE) }

    @Test
    fun measureCall() = capture("measure-call") { CallScreen(AppDesignDirection.MEASURE) }

    @Test
    fun paperHome() = capture("paper-home") { HomeScreen(AppDesignDirection.PAPER) }

    @Test
    fun paperCall() = capture("paper-call") { CallScreen(AppDesignDirection.PAPER) }

    @Test
    fun signalHome() = capture("signal-home") { HomeScreen(AppDesignDirection.SIGNAL) }

    @Test
    fun signalCall() = capture("signal-call") { CallScreen(AppDesignDirection.SIGNAL) }

    @Test
    fun paperPairing() = capture("paper-pairing") {
        AmanTheme(themeMode = ThemeMode.DARK, language = AppLanguage.AR, direction = AppDesignDirection.PAPER) {
            LiquidAuroraBackground {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBars)
                ) {
                    AdbPairingScreen(
                        status = AdbStatus(AdbLinkState.NOT_PAIRED, connectPort = 41593, pairingPort = 37625),
                        busy = false,
                        message = "",
                        onPair = { _, _, _, _ -> },
                        onGrant = {},
                    onVerify = {},
                        onBack = {}
                    )
                }
            }
        }
    }
}
