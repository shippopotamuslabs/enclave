package com.browntowndev.enclave.feature.chat

import androidx.compose.ui.test.assertIsNotEnabled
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
class ChatTopBarMenuTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `TEL_004 chat top bar overflow menu preserves new chat behavior and adds chat stats`() {
        val newChatCount = AtomicInteger(0)
        val chatStatsCount = AtomicInteger(0)

        composeExtension.setContent {
            EnclaveTheme {
                ChatTopBar(
                    onMenuClick = {},
                    onNewChatClick = { newChatCount.incrementAndGet() },
                    onViewChatStatsClick = { chatStatsCount.incrementAndGet() },
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Chat options").performClick()
        composeExtension.onNodeWithText("New chat").assertExists()
        composeExtension.onNodeWithText("View chat stats").assertExists()
        composeExtension.onNodeWithText("Coding environment").assertDoesNotExist()
        composeExtension.onNodeWithText("New chat").performClick()
        assertEquals(1, newChatCount.get())

        composeExtension.onNodeWithContentDescription("Chat options").performClick()
        composeExtension.onNodeWithText("View chat stats").performClick()
        assertEquals(1, chatStatsCount.get())
    }

    @Test
    fun `coding environment overflow entry displays active environment and triggers callback`() {
        val codingEnvClicks = AtomicInteger(0)

        composeExtension.setContent {
            EnclaveTheme {
                ChatTopBar(
                    onMenuClick = {},
                    onNewChatClick = {},
                    codingEnvironmentMenu =
                        CodingEnvironmentMenuUi(
                            activeEnvironment = "node-typescript",
                            enabled = true,
                        ),
                    onCodingEnvironmentClick = { codingEnvClicks.incrementAndGet() },
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Chat options").performClick()
        composeExtension.onNodeWithText("Coding environment").assertExists()
        composeExtension.onNodeWithText("node-typescript").assertExists()
        composeExtension.onNodeWithText("Coding environment").performClick()
        assertEquals(1, codingEnvClicks.get())
    }

    @Test
    fun `coding environment overflow entry is disabled while session is active`() {
        val codingEnvClicks = AtomicInteger(0)

        composeExtension.setContent {
            EnclaveTheme {
                ChatTopBar(
                    onMenuClick = {},
                    onNewChatClick = {},
                    codingEnvironmentMenu =
                        CodingEnvironmentMenuUi(
                            activeEnvironment = "node-typescript",
                            enabled = false,
                        ),
                    onCodingEnvironmentClick = { codingEnvClicks.incrementAndGet() },
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Chat options").performClick()
        composeExtension.onNodeWithText("Coding environment").assertIsNotEnabled()
        composeExtension.onNodeWithText("node-typescript").assertExists()
        assertEquals(0, codingEnvClicks.get())
    }
}
