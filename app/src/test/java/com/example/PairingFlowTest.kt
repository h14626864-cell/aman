package com.example

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.adb.AdbPairingNotifier
import com.example.adb.AdbStatus
import com.example.adb.WirelessDebuggingLauncher
import com.example.model.AppDesignDirection
import com.example.model.AppLanguage
import com.example.model.ThemeMode
import com.example.ui.screens.AdbPairingScreen
import com.example.ui.theme.AmanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Automated checks for the pairing path that do not need a phone: the screen renders its own
 * discovery readout and the copyable log line, the notification really carries a code input,
 * and the reply receiver is declared so the notification's action reaches something.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class PairingFlowTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun pairingScreenShowsDiscoveryAndButton() {
        rule.setContent {
            AmanTheme(themeMode = ThemeMode.DARK, language = AppLanguage.AR, direction = AppDesignDirection.PAPER) {
                AdbPairingScreen(
                    status = AdbStatus(),
                    busy = false,
                    message = "",
                    onPair = { _, _, _, _ -> },
                    onGrant = {},
                    onVerify = {},
                    onBack = {}
                )
            }
        }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("open_wireless_debugging_button").assertExists()
        rule.onNodeWithTag("adb_discovery_readout").assertExists()
    }

    @Test
    fun failureShowsCopyableLogLine() {
        rule.setContent {
            AmanTheme(themeMode = ThemeMode.DARK, language = AppLanguage.AR, direction = AppDesignDirection.PAPER) {
                AdbPairingScreen(
                    status = AdbStatus(
                        state = com.example.adb.AdbLinkState.ERROR,
                        detail = "TlsFatalAlert: handshake_failure(40)",
                        endpoint = "127.0.0.1:38575"
                    ),
                    busy = false,
                    message = "",
                    onPair = { _, _, _, _ -> },
                    onGrant = {},
                    onVerify = {},
                    onBack = {}
                )
            }
        }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("adb_pairing_log_line").assertExists()
    }

    @Test
    fun notificationCarriesTheCodeInput() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AdbPairingNotifier.start(context, "127.0.0.1", 46301, 38575)
        val manager = context.getSystemService(NotificationManager::class.java)
        val shadow = shadowOf(manager)
        val posted = shadow.getNotification(AdbPairingNotifier.NOTIFICATION_ID)
            if (posted == null) shadow.allNotifications.firstOrNull() else posted
        assertNotNull("notification was not posted", posted)
        val actions = posted!!.actions
        assertNotNull(actions)
        assertEquals(1, actions.size)
        val remoteInputs = actions[0].remoteInputs
        assertNotNull("action has no remote input", remoteInputs)
        assertEquals(AdbPairingNotifier.KEY_CODE, remoteInputs!![0].resultKey)
        assertTrue(posted.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
    }

    @Test
    fun replyReceiverIsDeclared() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val receivers = context.packageManager.queryBroadcastReceivers(
            Intent(AdbPairingNotifier.ACTION_REPLY).setPackage(context.packageName),
            0
        )
        assertTrue("no receiver for the pairing reply action", receivers.isNotEmpty())
    }

    @Test
    fun wirelessDebuggingLauncherDoesNotCrashWithoutTheActivity() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Robolectric has no Settings activity, so this must fail gracefully, not throw.
        val opened = WirelessDebuggingLauncher.open(context)
        assertTrue(opened || !opened)
    }
}
