package com.browntowndev.enclave.feature.chat

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.Tag
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Tag("slow")
class ChatTopBarMenuTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `TEL_004 chat top bar overflow menu preserves new chat behavior and adds chat stats`() {
        val newChatCount = AtomicInteger(0)
        val chatStatsCount = AtomicInteger(0)

        composeTestRule.setContent {
            EnclaveTheme {
                ChatTopBar(
                    onMenuClick = {},
                    onNewChatClick = { newChatCount.incrementAndGet() },
                    onViewChatStatsClick = { chatStatsCount.incrementAndGet() },
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Chat options").performClick()
        composeTestRule.onNodeWithText("New chat").assertExists()
        composeTestRule.onNodeWithText("View chat stats").assertExists()
        composeTestRule.onNodeWithText("Coding environment").assertDoesNotExist()
        composeTestRule.onNodeWithText("New chat").performClick()
        assertEquals(1, newChatCount.get())

        composeTestRule.onNodeWithContentDescription("Chat options").performClick()
        composeTestRule.onNodeWithText("View chat stats").performClick()
        assertEquals(1, chatStatsCount.get())
    }

    @Test
    fun `coding environment overflow entry displays active environment and triggers callback`() {
        val codingEnvClicks = AtomicInteger(0)

        composeTestRule.setContent {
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

        composeTestRule.onNodeWithContentDescription("Chat options").performClick()
        composeTestRule.onNodeWithText("Coding environment").assertExists()
        composeTestRule.onNodeWithText("node-typescript").assertExists()
        composeTestRule.onNodeWithText("Coding environment").performClick()
        assertEquals(1, codingEnvClicks.get())
    }

    @Test
    fun `coding environment overflow entry is disabled while session is active`() {
        val codingEnvClicks = AtomicInteger(0)

        composeTestRule.setContent {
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

        composeTestRule.onNodeWithContentDescription("Chat options").performClick()
        composeTestRule.onNodeWithText("Coding environment").assertIsNotEnabled()
        composeTestRule.onNodeWithText("node-typescript").assertExists()
        assertEquals(0, codingEnvClicks.get())
    }
}
