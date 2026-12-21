package com.browntowndev.enclave.feature.chat.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.components.messagebubble.MessageBubble
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(instrumentedPackages = ["androidx.loader.content"])
@Tag("slow")
class MessageBubbleTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `short plain message does not show expand chevron`() {
        composeExtension.setContent {
            EnclaveTheme {
                MessageBubble(
                    message =
                        ChatMessage(
                            id = "1",
                            chatId = "c1",
                            role = MessageRole.User,
                            content = ContentUi(text = "Hi"),
                            formattedTimestamp = "10:00 AM",
                        ),
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Expand message").assertDoesNotExist()
    }

    @Test
    fun `long plain message expand control toggles`() {
        val longBody = (1..15).joinToString("\n") { "Line $it ".repeat(12) }
        composeExtension.setContent {
            EnclaveTheme {
                MessageBubble(
                    message =
                        ChatMessage(
                            id = "2",
                            chatId = "c1",
                            role = MessageRole.User,
                            content = ContentUi(text = longBody),
                            formattedTimestamp = "10:01 AM",
                        ),
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Expand message").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Expand message").performClick()
        composeExtension.onNodeWithContentDescription("Collapse message").assertIsDisplayed()

        composeExtension.onNodeWithContentDescription("Collapse message").performClick()
        composeExtension.onNodeWithContentDescription("Expand message").assertIsDisplayed()
    }

    @Test
    fun `code fence message shows copy code control`() {
        composeExtension.setContent {
            EnclaveTheme {
                MessageBubble(
                    message =
                        ChatMessage(
                            id = "3",
                            chatId = "c1",
                            role = MessageRole.User,
                            content =
                                ContentUi(
                                    text =
                                        """
                                        ```
                                        fun main() {}
                                        ```
                                        """.trimIndent(),
                                ),
                            formattedTimestamp = "10:02 AM",
                        ),
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Copy code").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Expand message").assertDoesNotExist()
    }
}
