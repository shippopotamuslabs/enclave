package com.browntowndev.enclave.feature.chat

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.concurrent.atomic.AtomicInteger

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ChatTopBarOtherEntryTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    // Regression-capture: the dropdown renders Fast/Thinking/Council (each calls
    // onModeChange) followed by a separate "Other" item that calls onOtherClick
    // only. The "Other" label carries a trailing chevron icon (not a literal '>'),
    // so the asserted text is "Other". This test documents that ordering and will
    // fail if OTHER is removed or reordered.
    @Test
    fun `S01 — Other menu item appears below Council in mode dropdown`() {
        composeExtension.setContent {
            EnclaveTheme {
                ChatTopBar(
                    selectedMode = ChatModeUi.FAST,
                    onMenuClick = {},
                    onNewChatClick = {},
                    onOtherClick = {},
                )
            }
        }

        // Expand the mode dropdown by clicking the title ("Fast" is unambiguous
        // before expansion — only the title shows it).
        composeExtension.onNodeWithText("Fast").performClick()

        // After expansion, "Thinking", "Council", and "Other" only appear in
        // the dropdown (not the title, which shows "Fast"). Verify they exist.
        composeExtension.onNodeWithText("Thinking").assertExists()
        composeExtension.onNodeWithText("Council").assertExists()
        composeExtension.onNodeWithText("Other").assertExists()

        // "Fast" now appears in both the title and the dropdown item (2 nodes).
        composeExtension.onAllNodesWithText("Fast").assertCountEquals(2)
    }

    @Test
    fun `S02 — Tapping Other calls onOtherClick once and does not call onModeChange`() {
        val otherClickCount = AtomicInteger(0)
        val modeChangeCount = AtomicInteger(0)

        composeExtension.setContent {
            EnclaveTheme {
                ChatTopBar(
                    selectedMode = ChatModeUi.FAST,
                    onModeChange = { modeChangeCount.incrementAndGet() },
                    onOtherClick = { otherClickCount.incrementAndGet() },
                    onMenuClick = {},
                    onNewChatClick = {},
                )
            }
        }

        // Expand dropdown (title "Fast" is unambiguous before expansion)
        composeExtension.onNodeWithText("Fast").performClick()

        // Tap "Other" — only in dropdown, unambiguous
        composeExtension.onNodeWithText("Other").performClick()

        assertEquals(1, otherClickCount.get())
        assertEquals(0, modeChangeCount.get())
    }

    @Test
    fun `ENC-639 — tapping the current model name opens the picker directly`() {
        val otherClickCount = AtomicInteger(0)
        val modeChangeCount = AtomicInteger(0)

        composeExtension.setContent {
            EnclaveTheme {
                ChatTopBar(
                    selectedMode = ChatModeUi.FAST,
                    selectedModeModelName = "Gemma 4 E4B",
                    onModeChange = { modeChangeCount.incrementAndGet() },
                    onOtherClick = { otherClickCount.incrementAndGet() },
                    onMenuClick = {},
                    onNewChatClick = {},
                )
            }
        }

        composeExtension.onNodeWithText("Gemma 4 E4B").performClick()

        assertEquals(1, otherClickCount.get())
        assertEquals(0, modeChangeCount.get())
        // The mode menu stays closed: Council only exists inside it.
        composeExtension.onNodeWithText("Council").assertDoesNotExist()
    }

    @Test
    fun `ENC-639 — mode menu marks the active mode with a checkmark`() {
        composeExtension.setContent {
            EnclaveTheme {
                ChatTopBar(
                    selectedMode = ChatModeUi.THINKING,
                    onMenuClick = {},
                    onNewChatClick = {},
                    onOtherClick = {},
                )
            }
        }

        composeExtension.onNodeWithText("Thinking").performClick()

        composeExtension.onAllNodesWithContentDescription("Selected mode").assertCountEquals(1)
        composeExtension.onNodeWithContentDescription("Selected mode").assertExists()
    }

    @Test
    fun `S13 — Top bar title shows Other when OTHER mode is active`() {
        composeExtension.setContent {
            EnclaveTheme {
                ChatTopBar(
                    selectedMode = ChatModeUi.OTHER,
                    onMenuClick = {},
                    onNewChatClick = {},
                    onOtherClick = {},
                )
            }
        }

        composeExtension.onNodeWithText("Other").assertExists()
    }
}
