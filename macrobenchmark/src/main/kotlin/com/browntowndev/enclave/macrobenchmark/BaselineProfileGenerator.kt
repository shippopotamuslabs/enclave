package com.browntowndev.enclave.macrobenchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ENC-1115: generates the in-APK Baseline Profile committed at
 * `app/src/main/generated/baselineProfiles/baseline-prof.txt` (plus
 * `startup-prof.txt` for the cold-start rules). Generate on a connected
 * device with `./gradlew :app:generateBaselineProfile`; never run in CI.
 *
 * Entrypoints exercised, all verified in the app sources:
 * - Launcher activity: `.presentation.MainActivity`, the sole
 *   MAIN/LAUNCHER activity in `app/src/main/AndroidManifest.xml`. Cold
 *   start lands on `Routes.CHAT` ("chat") when onboarding is complete and
 *   no model download is required (`MainViewModel` initialRoute);
 *   `ChatNavGraph.chatDestination` hosts it as `Routes.CHAT_WITH_ID`
 *   ("chat?chatId={chatId}").
 * - History: the chat top bar menu button (`ChatTopBar`, content
 *   description "Open history") navigates to `Routes.HISTORY`
 *   ("history"); tapping a `HistoryChatItem` row navigates back to
 *   `Routes.CHAT_WITH_ID` with that chat's id (`EnclaveNavGraph`
 *   history actions).
 * - Message list: the `LazyColumn` in
 *   `feature/chat/.../messagelist/MessageList.kt`.
 *
 * Seeding assumptions (device state the orchestrator must prepare):
 * - The vault is already unlocked (cached DEK). If `MainViewModel` finds
 *   the vault locked it shows `UnlockVaultScreen` instead of chat, and
 *   generation profiles only that screen. Onboarding must be complete
 *   and models initialized, or startup lands on onboarding/download.
 * - At least one conversation exists in History and its first row under
 *   the PINNED (or RECENT) header is that conversation; ideally the most
 *   recent chat has ~20+ messages so the message list actually scrolls
 *   (an empty chat renders the empty state and the swipes are no-ops).
 * - The plugin installs its synthetic nonMinifiedRelease build of the
 *   app (signing copied from the release build type when that is
 *   configured). If that signer differs from the install holding the
 *   seeded data, Android clears the data on install, so seed after the
 *   first generation install.
 * - Device is API 33+ (rootless profile capture) or rooted; Enclave's
 *   minSdk is 34, so any device that can install the app qualifies.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startup() =
        baselineProfileRule.collect(
            packageName = PACKAGE_NAME,
            includeInStartupProfile = true,
        ) {
            pressHome()
            startActivityAndWait()
        }

    @Test
    fun chatOpenAndScroll() =
        baselineProfileRule.collect(
            packageName = PACKAGE_NAME,
        ) {
            pressHome()
            startActivityAndWait()

            // Chat top bar -> History route. Fail loudly if the chat
            // screen never appeared (vault locked, onboarding, or an
            // unseeded device would otherwise profile the wrong screen).
            val historyButton =
                checkNotNull(device.wait(Until.findObject(By.desc(OPEN_HISTORY_DESC)), WAIT_TIMEOUT_MS)) {
                    "Chat top bar '$OPEN_HISTORY_DESC' not found; vault unlocked and onboarding complete?"
                }
            historyButton.click()
            device.waitForIdle()

            // First seeded conversation under the PINNED/RECENT header.
            device.click(device.displayWidth / 2, firstChatRowClickY())
            check(device.wait(Until.hasObject(By.desc(OPEN_HISTORY_DESC)), WAIT_TIMEOUT_MS)) {
                "Chat screen did not reappear after opening a conversation; seeded chat row missed?"
            }
            device.waitForIdle()

            // MessageList is a non-reversed LazyColumn that starts
            // scrolled to the latest message, so traveling into older
            // history is a finger swipe DOWN (top -> bottom of screen),
            // and returning to the latest message is a swipe UP.
            repeat(SCROLL_INTO_HISTORY_SWIPES) {
                swipeVertically(SWIPE_TOP_FRACTION, SWIPE_BOTTOM_FRACTION)
                device.waitForIdle()
            }
            repeat(SCROLL_BACK_SWIPES) {
                swipeVertically(SWIPE_BOTTOM_FRACTION, SWIPE_TOP_FRACTION)
                device.waitForIdle()
            }
        }

    /**
     * Y of the first chat row: just below its PINNED/RECENT section
     * header (`EnclaveSectionHeader` renders the header uppercased, and
     * History renders PINNED before RECENT — wait PINNED first so a
     * pinned-only seed does not burn the full timeout on RECENT). Fails
     * loudly when neither header exists (no seeded conversations)
     * rather than tapping a blind coordinate.
     */
    private fun MacrobenchmarkScope.firstChatRowClickY(): Int {
        val density = instrumentation.targetContext.resources.displayMetrics.density
        val header =
            device.wait(Until.findObject(By.text(PINNED_HEADER)), WAIT_TIMEOUT_MS)
                ?: device.wait(Until.findObject(By.text(RECENT_HEADER)), WAIT_TIMEOUT_MS)
                ?: error("No $PINNED_HEADER or $RECENT_HEADER section in History; seed at least one conversation")
        return header.visibleBounds.bottom + (CHAT_ROW_HEIGHT_DP * density / 2).toInt()
    }

    /** Vertical finger swipe at screen center between two height fractions. */
    private fun MacrobenchmarkScope.swipeVertically(
        fromFraction: Double,
        toFraction: Double,
    ) {
        val centerX = device.displayWidth / 2
        device.swipe(
            centerX,
            (device.displayHeight * fromFraction).toInt(),
            centerX,
            (device.displayHeight * toFraction).toInt(),
            SWIPE_STEPS,
        )
    }

    private companion object {
        const val PACKAGE_NAME = "com.browntowndev.enclave"
        const val OPEN_HISTORY_DESC = "Open history"
        const val RECENT_HEADER = "RECENT"
        const val PINNED_HEADER = "PINNED"
        const val WAIT_TIMEOUT_MS = 10_000L
        const val SCROLL_INTO_HISTORY_SWIPES = 5
        const val SCROLL_BACK_SWIPES = 3
        const val SWIPE_STEPS = 20
        const val CHAT_ROW_HEIGHT_DP = 72f
        const val SWIPE_TOP_FRACTION = 0.35
        const val SWIPE_BOTTOM_FRACTION = 0.75
    }
}
