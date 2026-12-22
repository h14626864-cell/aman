package com.example

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.example.model.AmanSettings
import com.example.model.AppDesignDirection
import com.example.model.AppLanguage
import com.example.model.LiveCallUiState
import com.example.model.SimSelectionMode
import com.example.model.ThemeMode
import com.example.ui.screens.KeypadScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SignUpScreen
import com.example.ui.theme.AmanTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the first screens a new user sees, straight from the Compose code, and writes them as
 * PNGs so the design can be reviewed without a device.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val outDir = File("build/outputs/screenshots").apply { mkdirs() }

    private fun shoot(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        // No infinite animations to wait for: drive the clock ourselves and capture.
        rule.setContent {
            AmanTheme(
                themeMode = ThemeMode.LIGHT,
                language = AppLanguage.AR,
                direction = AppDesignDirection.PAPER
            ) {
                content()
            }
        }
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        FileOutputStream(File(outDir, "$name.png")).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun onboarding() {
        shoot("01_onboarding") { OnboardingScreen(onFinish = {}) }
    }

    @Test
    fun signUp() {
        shoot("02_signup") {
            SignUpScreen(busy = false, error = null, onSubmit = { _, _, _, _ -> })
        }
    }

    @Test
    fun dialer() {
        shoot("03_dialer") {
            KeypadScreen(
                number = "",
                matchedContact = null,
                settings = AmanSettings(),
                liveCallState = LiveCallUiState(),
                isDefaultDialer = true,
                simAccounts = emptyList(),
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
                onDismissFirstRunBanner = {},
                onOpenAdbPairing = {}
            )
        }
    }
}
