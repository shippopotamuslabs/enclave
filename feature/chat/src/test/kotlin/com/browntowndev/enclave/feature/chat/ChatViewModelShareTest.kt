package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.share.SharedChat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelShareTest {
    private lateinit var viewModel: ChatViewModel
    private lateinit var shareChatUseCase: FakeShareChatUseCase
    private lateinit var importSharedChatUseCase: FakeImportSharedChatUseCase

    @BeforeEach
    fun setup() {
        shareChatUseCase = FakeShareChatUseCase()
        importSharedChatUseCase = FakeImportSharedChatUseCase()

        val settingsUseCases = FakeChatSettingsUseCases()
        val chatUseCases = FakeChatUseCases()
        val stageImageAttachmentUseCase = FakeStageImageAttachmentUseCase()
        val savedStateHandle = SavedStateHandle(mapOf("chatId" to "chat-1"))
        val cancelInferenceUseCase = FakeCancelInferenceUseCase()
        val inferenceLockManager = FakeInferenceLockManager()
        val modelDisplayNameUseCase = FakeGetModelDisplayNameUseCase()
        val activeModelProvider = FakeActiveModelProvider()
        val toolExecutionEventPort = FakeToolExecutionEventPort()
        val errorHandler = FakeViewModelErrorHandler()
        val activeChatTurnSnapshotPort = FakeActiveChatTurnSnapshotPort()
        val playbackController = FakeTtsPlaybackController()
        val studioRepository = FakeStudioPort()

        viewModel =
            ChatViewModelTestSupport.createViewModel(
                settingsUseCases = settingsUseCases,
                chatUseCases = chatUseCases,
                savedStateHandle = savedStateHandle,
                cancelInferenceUseCase = cancelInferenceUseCase,
                inferenceLockManager = inferenceLockManager,
                modelDisplayNamesUseCase = modelDisplayNameUseCase,
                activeModelProvider = activeModelProvider,
                toolExecutionEventPort = toolExecutionEventPort,
                errorHandler = errorHandler,
                activeChatTurnSnapshotPort = activeChatTurnSnapshotPort,
                playbackController = playbackController,
                studioRepository = studioRepository,
                shareChatUseCase = shareChatUseCase,
                importSharedChatUseCase = importSharedChatUseCase,
                chatRepository = FakeChatPort(),
                exportArtifactDocumentsUseCase = FakeExportArtifactDocumentsUseCase(),
                stageImageAttachmentUseCase = stageImageAttachmentUseCase,
            )
    }

    @Test
    fun `onShareTurn should transition to Success`() =
        runTest {
            val messageId = MessageId("msg-1")
            val shareUrl = "https://share.url/123"
            val sharedChat = SharedChat("123", emptyList(), createdAt = 0, expiresAt = 0, shareUrl = shareUrl)

            shareChatUseCase.result = Result.success(sharedChat)

            viewModel.uiState.test {
                // Initial state
                assertEquals(ShareState.Idle, awaitItem().shareState)

                // When
                viewModel.chatShareActions.onShareClick(messageId)
                runCurrent()
                assertEquals(ShareState.ShowingSheet, awaitItem().shareState)

                viewModel.chatShareActions.onShareTurn()
                runCurrent()

                // Wait for Success state
                var lastState = awaitItem().shareState
                while (lastState !is ShareState.Success) {
                    lastState = awaitItem().shareState
                }
                assertEquals(shareUrl, (lastState as ShareState.Success).shareUrl)
            }
        }

    @Test
    fun `onShareFullChat should transition to Success`() =
        runTest {
            val shareUrl = "https://share.url/full"
            val sharedChat = SharedChat("full", emptyList(), createdAt = 0, expiresAt = 0, shareUrl = shareUrl)

            shareChatUseCase.result = Result.success(sharedChat)

            viewModel.uiState.test {
                assertEquals(ShareState.Idle, awaitItem().shareState)

                // When
                viewModel.chatShareActions.onShareFullChat()
                runCurrent()

                // Wait for Success state
                var lastState = awaitItem().shareState
                while (lastState !is ShareState.Success) {
                    lastState = awaitItem().shareState
                }
                assertEquals(shareUrl, (lastState as ShareState.Success).shareUrl)
            }
        }

    @Test
    fun `onLoadSharedChat should set generic error state when getSharedChat fails`() =
        runTest {
            shareChatUseCase.getSharedChatResult =
                Result.failure(Exception("Chat not found"))

            viewModel.uiState.test {
                awaitItem()

                viewModel.chatShareActions.onLoadSharedChat("bad-id")
                runCurrent()

                var lastState = awaitItem().shareState
                while (lastState !is ShareState.Error) {
                    lastState = awaitItem().shareState
                }
                // ENC-275: raw exception text never surfaces as copy; untyped
                // failures map to the generic kind's presentation string.
                assertEquals(
                    "Couldn't share this conversation. Please try again.",
                    (lastState as ShareState.Error).message,
                )
            }
        }

    @Test
    fun `onLoadSharedChat should emit ImportedChat event only after confirmation`() =
        runTest {
            val sharedChat =
                SharedChat(
                    id = "123",
                    messages =
                        listOf(
                            com.browntowndev.enclave.domain.model.share
                                .SharedMessage("user", "Hello", 0),
                        ),
                    createdAt = 0,
                    expiresAt = 0,
                    shareUrl = "",
                )
            val expectedChatId = ChatId("imported-chat-id")

            shareChatUseCase.getSharedChatResult = Result.success(sharedChat)
            importSharedChatUseCase.result = expectedChatId

            viewModel.shareUiEvents.test {
                viewModel.chatShareActions.onLoadSharedChat("123")
                runCurrent()

                viewModel.uiState.test {
                    var state = awaitItem()
                    while (state.shareState !is ShareState.PendingImportConfirmation) {
                        state = awaitItem()
                    }
                    assertEquals(
                        ShareState.PendingImportConfirmation(messageCount = 1),
                        state.shareState,
                    )
                    cancelAndIgnoreRemainingEvents()
                }
                assertEquals(emptyList<SharedChat>(), importSharedChatUseCase.calls)

                viewModel.chatShareActions.onConfirmSharedChatImport()
                runCurrent()

                val event = awaitItem()
                assertEquals(ShareUiEvent.ImportedChat(expectedChatId.value), event)
            }
            assertEquals(listOf(sharedChat), importSharedChatUseCase.calls)
        }

    @Test
    fun `onCancelSharedChatImport should persist nothing`() =
        runTest {
            val sharedChat =
                SharedChat(
                    id = "123",
                    messages =
                        listOf(
                            com.browntowndev.enclave.domain.model.share
                                .SharedMessage("user", "Hello", 0),
                        ),
                    createdAt = 0,
                    expiresAt = 0,
                    shareUrl = "",
                )
            shareChatUseCase.getSharedChatResult = Result.success(sharedChat)

            viewModel.chatShareActions.onLoadSharedChat("123")
            runCurrent()
            viewModel.chatShareActions.onCancelSharedChatImport()
            viewModel.chatShareActions.onConfirmSharedChatImport()
            runCurrent()

            assertEquals(ShareState.Idle, viewModel.uiState.value.shareState)
            assertEquals(emptyList<SharedChat>(), importSharedChatUseCase.calls)
        }
}
