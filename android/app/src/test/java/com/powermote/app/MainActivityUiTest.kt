package com.powermote.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Runs the real Compose UI on the JVM (Robolectric) and walks through the
 * first-run setup, the home screen, dialogs, deep links and settings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainActivityUiTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var context: Context

    // Closed local port: PcClient gets "connection refused" quickly, like an offline PC.
    private val offlineTarget = PcTarget("127.0.0.1", 9, "my-secret-token")
    private val offlineMac = "AA:BB:CC:DD:EE:FF"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("powermote_settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** Waits for any of [needles] to appear as text (snackbars or dialog rows). */
    private fun awaitText(vararg needles: String, timeoutMs: Long = 25_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            compose.waitForIdle()
            val found = needles.any { needle ->
                compose.onAllNodesWithText(needle, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            if (found) return
            // Real time lets the IO coroutine finish and its main-thread continuation run.
            Thread.sleep(100)
        }
        throw AssertionError("Expected one of ${needles.joinToString()} to appear within ${timeoutMs}ms")
    }

    private fun launchApp(command: String? = null, share: String? = null) {
        compose.setContent {
            val store = remember { SettingsStore(context) }
            var mode by remember { mutableStateOf(store.themeMode) }
            PowerMoteTheme(mode = mode) {
                PowerMoteApp(
                    store = store,
                    themeMode = mode,
                    onThemeModeChange = {
                        mode = it
                        store.themeMode = it
                    },
                    incomingCommand = command,
                    incomingShare = share,
                )
            }
        }
    }

    @Test
    fun firstRun_onboardingThenValidatesThenSavesAndShowsHome() {
        launchApp()

        // Fresh install starts with the 3-step onboarding.
        compose.onNodeWithText("Start the server on your PC").assertIsDisplayed()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Same Wi-Fi — or Tailscale").assertIsDisplayed()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Pair in seconds").assertIsDisplayed()
        compose.onNodeWithText("Connect my PC").performClick()

        // Then the setup screen with the Wi-Fi pairing option.
        compose.onNodeWithText("Connect your PC").assertIsDisplayed()
        compose.onNodeWithText("Pair on your Wi-Fi").assertIsDisplayed()
        compose.onNodeWithText("Find my PC on Wi-Fi").assertIsDisplayed()
        compose.onNodeWithText("Test connection").assertIsDisplayed()

        // Saving empty fields keeps us here and shows what is missing.
        compose.onNodeWithText("Save & connect").performClick()
        compose.onNodeWithText("Enter your PC's address").assertIsDisplayed()
        compose.onNodeWithText("Enter the token shown on the PC").assertIsDisplayed()
        compose.onNodeWithText("Connect your PC").assertIsDisplayed()

        // Fill in the three fields like a user would (no pairing code field is shown yet).
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("127.0.0.1")
        fields[1].performTextClearance()
        fields[1].performTextInput("9")
        fields[2].performTextInput("my-secret-token")
        compose.onNodeWithText("Save & connect").performClick()

        // Home screen: four main commands, tools chips, media row.
        compose.onNodeWithText("What should\nyour PC do?").assertIsDisplayed()
        compose.onNodeWithText("Sleep").assertIsDisplayed()
        compose.onNodeWithText("Shut down").assertIsDisplayed()
        compose.onNodeWithText("Restart").assertIsDisplayed()
        compose.onNodeWithText("Lock").assertIsDisplayed()
        compose.onNodeWithText("Timer").assertExists()
        compose.onNodeWithText("Send to PC").assertExists()
        compose.onNodeWithText("Drop file").assertExists()
        compose.onNodeWithText("PC stats").assertExists()
        compose.onNodeWithText("Hibernate").assertExists()
        compose.onNodeWithText("Sign out").assertExists()
        compose.onNodeWithText("Monitor off").assertExists()
        compose.onNodeWithContentDescription("Play or pause").assertExists()
        compose.onNodeWithContentDescription("Next track").assertExists()
        compose.onNodeWithContentDescription("Mute").assertExists()
        // No MAC has been learned from a real PC yet, so Wake PC stays hidden.
        compose.onNodeWithText("Wake PC").assertDoesNotExist()

        assertEqualsTarget(offlineTarget, SettingsStore(context).load())
    }

    @Test
    fun home_showsWakeChipWhenMacIsKnown() {
        SettingsStore(context).save(offlineTarget.copy(mac = offlineMac))
        launchApp()

        compose.onNodeWithText("What should\nyour PC do?").assertIsDisplayed()
        compose.onNodeWithText("Wake PC").assertExists()
        compose.onNodeWithText("Timer").assertExists()
    }

    @Test
    fun home_commandAsksForConfirmationAndCancelDoesNothing() {
        SettingsStore(context).save(offlineTarget)
        launchApp()

        compose.onNodeWithText("Shut down").performClick()
        compose.onNodeWithText("Shut down your PC?").assertIsDisplayed()
        compose.onNodeWithText("Open apps will close and your PC will turn off.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("Shut down your PC?").assertDoesNotExist()
        compose.onNodeWithText("What should\nyour PC do?").assertIsDisplayed()
    }

    @Test
    fun sleepSkipsConfirmationWhenThePreferenceIsOff() {
        SettingsStore(context).save(offlineTarget)
        SettingsStore(context).confirmSleep = false
        launchApp()

        compose.onNodeWithText("Sleep").performClick()
        compose.onNodeWithText("Put your PC to sleep?").assertDoesNotExist()
        awaitText("Could not reach", "did not answer")
    }

    @Test
    fun gearButtonOpensSettingsAndBackReturnsHome() {
        SettingsStore(context).save(offlineTarget)
        launchApp()

        compose.onNodeWithContentDescription("PC settings").performClick()
        compose.onNodeWithText("PC settings").assertIsDisplayed()
        compose.onNodeWithText("Test connection").assertIsDisplayed()
        compose.onNodeWithText("Find my PC on Wi-Fi").assertIsDisplayed()
        compose.onNodeWithText("Use HTTPS").assertExists()
        compose.onNodeWithText("Ask before Sleep").assertExists()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("What should\nyour PC do?").assertIsDisplayed()
    }

    @Test
    fun settings_httpsToggleRevealsPathAndSleepSwitchPersists() {
        SettingsStore(context).save(offlineTarget)
        launchApp()

        compose.onNodeWithContentDescription("PC settings").performClick()
        compose.onNodeWithText("URL path (optional)").assertDoesNotExist()
        compose.onNodeWithTag("https-switch").performScrollTo().performClick()
        compose.onNodeWithText("URL path (optional)").assertExists()
        // Turning it off again hides the path field.
        compose.onNodeWithTag("https-switch").performScrollTo().performClick()
        compose.onNodeWithText("URL path (optional)").assertDoesNotExist()

        compose.onNodeWithTag("sleep-confirm-switch").performScrollTo().performClick()
        assertEquals(false, SettingsStore(context).confirmSleep)
        compose.onNodeWithTag("sleep-confirm-switch").performScrollTo().performClick()
        assertEquals(true, SettingsStore(context).confirmSleep)
    }

    @Test
    fun themeOptionSelectionPersists() {
        SettingsStore(context).save(offlineTarget)
        launchApp()

        compose.onNodeWithContentDescription("PC settings").performClick()
        compose.onNodeWithTag("theme-option-light").performScrollTo().performClick()
        assertEquals(ThemeMode.Light, SettingsStore(context).themeMode)
        compose.onNodeWithTag("theme-option-black").performScrollTo().performClick()
        assertEquals(ThemeMode.Black, SettingsStore(context).themeMode)
        compose.onNodeWithTag("theme-option-dark").performScrollTo().performClick()
        assertEquals(ThemeMode.Dark, SettingsStore(context).themeMode)
    }

    @Test
    fun scenesAskForConfirmationAndCancelDoesNothing() {
        val store = SettingsStore(context)
        store.save(offlineTarget)
        store.saveScenes(listOf(PcScene("movie", "Movie night", listOf("lock", "monitoroff"))))
        launchApp()

        compose.onNodeWithText("Scenes").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Movie night").performScrollTo().performClick()
        compose.onNodeWithText("Run \"Movie night\"?").assertIsDisplayed()
        compose.onAllNodesWithText("Lock → Monitor off", substring = true)[0].assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Run \"Movie night\"?").assertDoesNotExist()
    }

    @Test
    fun connectionDoctorReportsUnreachablePcAndCloses() {
        SettingsStore(context).save(offlineTarget)
        launchApp()

        compose.onNodeWithContentDescription("PC settings").performClick()
        compose.onNodeWithText("Connection doctor").performScrollTo().performClick()
        awaitText("Server unreachable")
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Copy report").assertDoesNotExist()
    }

    @Test
    fun timerDialogShowsActionsAndOptionsAndCloses() {
        SettingsStore(context).save(offlineTarget)
        launchApp()

        compose.onNodeWithText("Timer").performClick()
        compose.onNodeWithText("Run after…").assertIsDisplayed()
        compose.onNodeWithTag("timer-choice-sleep").assertExists()
        compose.onNodeWithTag("timer-choice-hibernate").assertExists()
        compose.onNodeWithTag("timer-choice-shutdown").assertExists()
        compose.onNodeWithTag("timer-choice-restart").assertExists()
        compose.onNodeWithTag("timer-choice-shutdown").performClick()
        compose.onNodeWithText("15 minutes").assertIsDisplayed()
        compose.onNodeWithText("30 minutes").assertIsDisplayed()
        compose.onNodeWithText("1 hour").assertIsDisplayed()
        compose.onNodeWithText("2 hours").assertIsDisplayed()

        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Run after…").assertDoesNotExist()
    }

    @Test
    fun pickingATimerOptionClosesDialogAndReportsUnreachablePc() {
        SettingsStore(context).save(offlineTarget)
        launchApp()

        compose.onNodeWithText("Timer").performClick()
        compose.onNodeWithText("30 minutes").performClick()

        compose.onNodeWithText("Run after…").assertDoesNotExist()
        awaitText("Could not reach", "did not answer")
    }

    @Test
    fun customButtonsFromCacheAskForConfirmation() {
        val store = SettingsStore(context)
        store.save(offlineTarget)
        store.saveCustomActions(listOf("Mute", "Open Notes"))
        launchApp()

        compose.onNodeWithText("On your PC").assertExists()
        compose.onNodeWithText("Mute").assertExists()
        compose.onNodeWithText("Open Notes").assertExists()

        compose.onNodeWithText("Mute").performScrollTo().performClick()
        compose.onNodeWithText("Run \"Mute\" on your PC?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Run \"Mute\" on your PC?").assertDoesNotExist()
    }

    @Test
    fun sendToPcScreenValidatesInputAndBackReturnsHome() {
        SettingsStore(context).save(offlineTarget)
        launchApp()

        compose.onNodeWithText("Send to PC").performClick()
        compose.onNodeWithText("Open link").assertIsDisplayed()
        compose.onNodeWithText("Copy to PC clipboard").assertIsDisplayed()

        // Empty -> error, still on the screen
        compose.onNodeWithText("Open link").performClick()
        compose.onNodeWithText("Type or paste something first.").assertIsDisplayed()

        // Not a link -> validation message
        compose.onNodeWithText("Link or text").performTextInput("not a link")
        compose.onNodeWithText("Open link").performClick()
        compose.onNodeWithText("Links must start with http:// or https://").assertIsDisplayed()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Open link").assertDoesNotExist()
        compose.onNodeWithText("What should\nyour PC do?").assertIsDisplayed()
    }

    @Test
    fun sharedTextOpensSendScreenPrefilled() {
        SettingsStore(context).save(offlineTarget)
        launchApp(share = "https://example.com/shared-link")

        compose.onNodeWithText("Open link").assertIsDisplayed()
        compose.onNodeWithText("Will open in your PC's browser").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Open link").assertDoesNotExist()
    }

    @Test
    fun deepLinkOpensConfirmationDialog() {
        SettingsStore(context).save(offlineTarget)
        launchApp(command = "lock")

        compose.onNodeWithText("Lock your PC?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Lock your PC?").assertDoesNotExist()
    }

    @Test
    fun pcStatsDialogReportsUnreachablePc() {
        SettingsStore(context).save(offlineTarget)
        launchApp()

        compose.onNodeWithText("PC stats").performClick()
        compose.onNodeWithText("PC status").assertIsDisplayed()
        awaitText("Could not reach", "did not answer")
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("PC status").assertDoesNotExist()
    }

    private fun assertEqualsTarget(expected: PcTarget, actual: PcTarget) {
        assertEquals(expected.host, actual.host)
        assertEquals(expected.port, actual.port)
        assertEquals(expected.token, actual.token)
        assertEquals(expected.mac, actual.mac)
        assertEquals(expected.https, actual.https)
        assertEquals(expected.basePath, actual.basePath)
    }
}
