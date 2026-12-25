package com.browntowndev.enclave.feature.chat

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1073 UI contract: a failed send leaves the user bubble in the
 * transcript, appends no assistant error bubble, and shows exactly one
 * snackbar notice above the input with Ok + Retry actions.
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class ChatSnackbarUiTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun failedSend_showsSnackbarNoticeAndNoTranscriptError(): TestResult =
        runComposeUiTest {
            var retriedNoticeId: Long? = null
            var dismissedNoticeId: Long? = null
            val notice =
                ChatNoticeMapper.noticeFor(
                    id = 1L,
                    kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
                    retryText = "Please summarize this document",
                )
            val uiState =
                ChatUiState(
                    messages =
                        listOf(
                            ChatMessage(
                                id = "user-1",
                                chatId = "chat-1",
                                role = MessageRole.User,
                                content = ContentUi(text = "Please summarize this document"),
                                formattedTimestamp = "10:30 AM",
                            ),
                        ),
                    isChatModelConfigured = true,
                    pendingNotices = listOf(notice),
                )

            setContent {
                EnclaveTheme(darkTheme = true) {
                    ChatScreen(
                        uiState = uiState,
                        onNavigateToHistory = {},
                        onNewChat = {},
                        onSendMessage = {},
                        onStopGenerating = {},
                        onModeChange = {},
                        onInputChange = {},
                        onEditMessage = {},
                        onPlayAudio = {},
                        onPauseAudio = {},
                        onImagesSelected = {},
                        onRemoveImage = {},
                        onFileSelected = {},
                        onClearFile = {},
                        onShieldTap = {},
                        onMicClick = {},
                        onNoticeRetry = { retriedNoticeId = it },
                        onNoticeDismiss = { dismissedNoticeId = it },
                    )
                }
            }

            // User bubble stays; the provider-down copy appears exactly once
            // (the snackbar), never as a transcript bubble.
            onNodeWithText("Please summarize this document").assertIsDisplayed()
            onAllNodesWithText("This model's providers are unavailable right now.").assertCountEquals(1)
            onNodeWithText("This model's providers are unavailable right now.").assertIsDisplayed()
            // Muted subtitle line under the title, plus the top-right X.
            onNodeWithText(
                "Check your API key, base URL, and account credits in Settings, then try again.",
            ).assertIsDisplayed()
            onNodeWithContentDescription("Dismiss").assertIsDisplayed()

            onNodeWithText("Retry").performClick()
            waitForIdle()
            assertEquals(1L, retriedNoticeId)
            assertTrue(dismissedNoticeId == 1L || dismissedNoticeId == null)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun closeButton_dismissesLikeOk(): TestResult =
        runComposeUiTest {
            var dismissedNoticeId: Long? = null
            val notice =
                ChatNoticeMapper.noticeFor(
                    id = 1L,
                    kind = ChatInferenceFailureKind.TRANSPORT_FAILURE,
                    retryText = "Please summarize this document",
                )
            val uiState =
                ChatUiState(
                    messages =
                        listOf(
                            ChatMessage(
                                id = "user-1",
                                chatId = "chat-1",
                                role = MessageRole.User,
                                content = ContentUi(text = "Please summarize this document"),
                                formattedTimestamp = "10:30 AM",
                            ),
                        ),
                    isChatModelConfigured = true,
                    pendingNotices = listOf(notice),
                )

            setContent {
                EnclaveTheme(darkTheme = true) {
                    ChatScreen(
                        uiState = uiState,
                        onNavigateToHistory = {},
                        onNewChat = {},
                        onSendMessage = {},
                        onStopGenerating = {},
                        onModeChange = {},
                        onInputChange = {},
                        onEditMessage = {},
                        onPlayAudio = {},
                        onPauseAudio = {},
                        onImagesSelected = {},
                        onRemoveImage = {},
                        onFileSelected = {},
                        onClearFile = {},
                        onShieldTap = {},
                        onMicClick = {},
                        onNoticeDismiss = { dismissedNoticeId = it },
                    )
                }
            }

            onNodeWithText("Try again in a few moments.").assertIsDisplayed()
            onNodeWithContentDescription("Dismiss").performClick()
            waitForIdle()
            assertEquals(1L, dismissedNoticeId)
        }
}
