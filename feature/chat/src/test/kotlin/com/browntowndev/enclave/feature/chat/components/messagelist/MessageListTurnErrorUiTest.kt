package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModelConfigurationUi
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorRowUi
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorUi
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class MessageListTurnErrorUiTest {
    private val userMessage =
        ChatMessage(
            id = "user-1",
            chatId = "chat-1",
            role = MessageRole.User,
            content = ContentUi(text = "Tell me a story"),
            formattedTimestamp = "10:00 AM",
        )

    private fun errorRow(
        noticeId: Long = 7L,
        canRetry: Boolean = true,
        cardVisible: Boolean = true,
        action: ChatTurnErrorAction? = ChatTurnErrorAction.OPEN_SETTINGS,
        statusLabel: String = "Not sent",
    ) = ChatTurnErrorRowUi(
        noticeId = noticeId,
        statusLabel = statusLabel,
        canRetry = canRetry,
        cardVisible = cardVisible,
        error =
            ChatTurnErrorUi(
                id = "turn-error-$noticeId",
                title = "Can't access this provider's key",
                body = "Add or update this key in Settings to use cloud chat.",
                primaryAction = action,
            ),
    )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun inlineErrorRendersBelowFailedUserMessageAndDispatchesActions(): TestResult =
        runComposeUiTest {
            val actions = mutableListOf<Pair<Long, ChatTurnErrorAction>>()
            val dismissed = mutableListOf<Long>()
            setContent {
                EnclaveTheme {
                    MessageList(
                        messages = listOf(userMessage),
                        hasActiveIndicator = false,
                        chatModelConfiguration = ChatModelConfigurationUi.CONFIGURED,
                        turnErrorsByMessageId = mapOf(userMessage.id to errorRow()),
                        onTurnErrorAction = { id, action -> actions += id to action },
                        onTurnErrorDismiss = { id -> dismissed += id },
                        isPreview = true,
                    )
                }
            }

            onNodeWithText("Tell me a story").assertIsDisplayed()
            onNodeWithText("Not sent").assertIsDisplayed()
            onNodeWithText("Can't access this provider's key").assertIsDisplayed()
            onNodeWithText("Open Settings").assertIsDisplayed().performClick()
            onNodeWithText("Retry").assertIsDisplayed().performClick()
            onNodeWithContentDescription("Dismiss error").assertIsDisplayed().performClick()

            assertEquals(listOf(7L to ChatTurnErrorAction.OPEN_SETTINGS, 7L to ChatTurnErrorAction.RETRY), actions)
            assertEquals(listOf(7L), dismissed)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun dismissedCardKeepsStatusAndRetry(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    MessageList(
                        messages = listOf(userMessage),
                        hasActiveIndicator = false,
                        chatModelConfiguration = ChatModelConfigurationUi.CONFIGURED,
                        turnErrorsByMessageId =
                            mapOf("user-1" to errorRow(noticeId = 1L, canRetry = true, cardVisible = false)),
                        isPreview = true,
                    )
                }
            }

            onNodeWithText("Not sent").assertIsDisplayed()
            onAllNodesWithText("Can't access this provider's key").assertCountEquals(0)
            onAllNodesWithText("Retry").assertCountEquals(1)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun nonRetryableTurnErrorHidesRetryPill(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    MessageList(
                        messages = listOf(userMessage.copy(id = "user-2", content = ContentUi(text = "Too large"))),
                        hasActiveIndicator = false,
                        chatModelConfiguration = ChatModelConfigurationUi.CONFIGURED,
                        turnErrorsByMessageId =
                            mapOf(
                                "user-2" to
                                    errorRow(
                                        noticeId = 2L,
                                        canRetry = false,
                                        cardVisible = false,
                                        action = null,
                                        statusLabel = "Prompt too large",
                                    ),
                            ),
                        isPreview = true,
                    )
                }
            }

            onNodeWithText("Prompt too large").assertIsDisplayed()
            onAllNodesWithText("Retry").assertCountEquals(0)
        }
}
