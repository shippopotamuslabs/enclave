package com.browntowndev.enclave.feature.chat.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacDockStopStateUi
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.junit.jupiter.RobolectricExtension

/** Dock checkpoint-stop states and non-destructive styling (ENC-1492). */
@ExtendWith(RobolectricExtension::class)
@Config(instrumentedPackages = ["androidx.loader.content"])
@Tag("slow")
class CacSessionDockStopUiTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `running dock Save and stop button triggers callback immediately without dialog`() {
        var stopClicks = 0
        composeExtension.setContent {
            EnclaveTheme {
                CacSessionBanner(
                    banner =
                        CacSessionBannerUi(
                            phase = CacSessionPhaseUi.RUNNING,
                            environment = "stratum",
                            project = "enclave",
                        ),
                    callbacks = CacSessionBannerCallbacks(onStopClick = { stopClicks++ }, onDismiss = {}),
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Save & stop").performClick()

        assertEquals(1, stopClicks)
    }

    @Test
    fun `saving dock displays Saving session copy and remains visible`() {
        composeExtension.setContent {
            EnclaveTheme {
                CacSessionBanner(
                    banner =
                        CacSessionBannerUi(
                            phase = CacSessionPhaseUi.RUNNING,
                            environment = "stratum",
                            project = "enclave",
                            stopState = CacDockStopStateUi.Saving,
                        ),
                    callbacks = CacSessionBannerCallbacks(onStopClick = {}, onDismiss = {}),
                )
            }
        }

        composeExtension.onNodeWithText("Saving session…").assertIsDisplayed()
        composeExtension.onNodeWithText("stratum").assertIsDisplayed()
    }

    @Test
    fun `failed dock keeps Running phase, shows failure copy, and Retry triggers callback`() {
        var stopClicks = 0
        composeExtension.setContent {
            EnclaveTheme {
                CacSessionBanner(
                    banner =
                        CacSessionBannerUi(
                            phase = CacSessionPhaseUi.RUNNING,
                            environment = "stratum",
                            project = "enclave",
                            stopState = CacDockStopStateUi.Failed,
                        ),
                    callbacks = CacSessionBannerCallbacks(onStopClick = { stopClicks++ }, onDismiss = {}),
                )
            }
        }

        composeExtension.onNodeWithText("Running").assertIsDisplayed()
        composeExtension.onNodeWithText("Couldn't save — session still running").assertIsDisplayed()
        composeExtension.onNodeWithText("Retry").performClick()

        assertEquals(1, stopClicks)
    }

    @Test
    fun `stopped dock shows saved branch and date summary with dismiss button`() {
        var dismissed = false
        composeExtension.setContent {
            EnclaveTheme {
                CacSessionBanner(
                    banner =
                        CacSessionBannerUi(
                            phase = CacSessionPhaseUi.STOPPED,
                            environment = "stratum",
                            project = "enclave",
                            stopState = CacDockStopStateUi.Saved(branch = "feat/checkpoints", dateLabel = "Jan 2"),
                        ),
                    callbacks = CacSessionBannerCallbacks(onStopClick = {}, onDismiss = { dismissed = true }),
                )
            }
        }

        composeExtension.onNodeWithText("Saved · feat/checkpoints · Jan 2").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Dismiss session banner").performClick()

        assertTrue(dismissed)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `live dock stop button never uses colors error`() {
        var errorColor = Color.Unspecified
        var accentColor = Color.Unspecified
        composeExtension.setContent {
            EnclaveTheme {
                errorColor = EnclaveThemeAccessor.colors.error
                accentColor = EnclaveThemeAccessor.colors.accent
                CacSessionBanner(
                    banner =
                        CacSessionBannerUi(
                            phase = CacSessionPhaseUi.RUNNING,
                            environment = "stratum",
                            project = "enclave",
                        ),
                    callbacks = CacSessionBannerCallbacks(onStopClick = {}, onDismiss = {}),
                )
            }
        }

        val bitmap =
            composeExtension.onNodeWithContentDescription("Save & stop").captureToImage().asAndroidBitmap()
        var errorPixels = 0
        var accentPixels = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                val pixel = bitmap.getPixel(x, y)
                if (pixel == errorColor.toArgb()) errorPixels++
                if (pixel == accentColor.toArgb()) accentPixels++
            }
        }

        assertEquals(
            0,
            errorPixels,
            "CacDockActionButton must not tint the live Save & stop button with colors.error",
        )
        assertTrue(accentPixels > 0, "Save & stop button should render with the accent tint")
    }
}
