package com.browntowndev.enclave.feature.chat.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.CacDockStopStateUi
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.annotation.Config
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

    @Test
    fun `live dock stop button never uses colors error`() {
        val source =
            generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
                .map {
                    File(
                        it,
                        "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/components/CacSessionDock.kt",
                    )
                }.first { it.isFile }
                .readText()
        val actionButtonBody = source.substringAfter("private fun CacDockActionButton(").substringBefore("\n@Composable")
        assertFalse(
            actionButtonBody.contains("colors.error"),
            "CacDockActionButton must not tint the live Save & stop button with colors.error",
        )
    }
}
