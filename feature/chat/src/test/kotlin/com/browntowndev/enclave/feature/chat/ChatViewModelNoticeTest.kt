package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.ChatTurnTiming
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** ENC-1073: notice queue dismiss / retry / clear behavior in [ChatViewModel]. */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelNoticeTest {
    private val settingsUseCases = FakeChatSettingsUseCases()
    private val chatUseCases = FakeChatUseCases()
    private val stageImageAttachmentUseCase = FakeStageImageAttachmentUseCase()
    private val cancelInferenceUseCase = FakeCancelInferenceUseCase()
    private val inferenceLockManager = FakeInferenceLockManager()
    private val toolExecutionEventPort = FakeToolExecutionEventPort()
    private val modelDisplayNamesUseCase = FakeGetModelDisplayNameUseCase()
    private val errorHandler = FakeViewModelErrorHandler()
    private val loggingPort = FakeLoggingPort()
    private val activeChatTurnStore = FakeActiveChatTurnSnapshotPort()
    private val playbackController = FakeTtsPlaybackController()
    private val studioRepository = FakeStudioPort()
    private val shareChatUseCase = FakeShareChatUseCase()
    private val chatRepository = FakeChatPort()

    private lateinit var viewModel: ChatViewModel
    private lateinit var harness: ChatViewModelTestSupport.Harness

    @BeforeEach
    fun setUp() {
        val activeModelProvider = FakeActiveModelProvider()
        activeModelProvider.configuration =
            ActiveModelConfiguration(
                modelId = "vision-model",
                id = ApiModelConfigurationId("vision-config"),
                isLocal = false,
                name = "Vision",
                systemPrompt = null,
                temperature = 0.7,
                topK = 40,
                topP = 0.95,
                maxTokens = 512,
                minP = 0.0,
                repetitionPenalty = 1.1,
                contextWindow = 4096,
                thinkingEnabled = false,
                isMultimodal = true,
            )
        chatUseCases.getChatUseCase.flow = MutableStateFlow<List<Message>>(emptyList())
        settingsUseCases.assignments.getDefaultModels.flow =
            MutableStateFlow(
                listOf(
                    DefaultModelAssignment(
                        modelType = ModelType.DEFAULT,
                        localConfigId = LocalModelConfigurationId("local-fast-1"),
                    ),
                ),
            )
        mockSubmitPrompt(
            chatUseCases = chatUseCases,
            userMessageId = MessageId("user-retry-1"),
            chatId = ChatId("chat-retry-1"),
        )
        chatUseCases.generateChatResponseUseCase.flow =
            flow {
                awaitCancellation()
            }

        harness =
            ChatViewModelTestSupport.createHarness(
                settingsUseCases = settingsUseCases,
                chatUseCases = chatUseCases,
                savedStateHandle = SavedStateHandle(),
                cancelInferenceUseCase = cancelInferenceUseCase,
                inferenceLockManager = inferenceLockManager,
                modelDisplayNamesUseCase = modelDisplayNamesUseCase,
                activeModelProvider = activeModelProvider,
                toolExecutionEventPort = toolExecutionEventPort,
                errorHandler = errorHandler,
                loggingPort = loggingPort,
                activeChatTurnSnapshotPort = activeChatTurnStore,
                playbackController = playbackController,
                studioRepository = studioRepository,
                shareChatUseCase = shareChatUseCase,
                chatRepository = chatRepository,
                exportArtifactDocumentsUseCase = FakeExportArtifactDocumentsUseCase(),
                stageImageAttachmentUseCase = stageImageAttachmentUseCase,
            )
        viewModel = harness.viewModel
    }

    private fun enqueue(notice: ChatNotice) {
        viewModel.mutableNoticeQueueFlow().value = viewModel.noticeQueue + notice
    }

    private fun retryNotice(id: Long): ChatNotice =
        ChatNoticeMapper.noticeFor(
            id = id,
            kind = ChatInferenceFailureKind.TRANSPORT_FAILURE,
            retryText = "Please retry this",
        )

    @Test
    fun `dismissChatNotice removes exactly that notice`() {
        val first = retryNotice(1L)
        val second =
            ChatNoticeMapper.noticeFor(
                id = 2L,
                kind = ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED,
                retryText = null,
            )
        enqueue(first)
        enqueue(second)

        viewModel.dismissChatNotice(first.id)

        assertEquals(listOf(second), viewModel.noticeQueue)
    }

    @Test
    fun `dismissChatNoticeCard hides card while keeping retry text and target`() {
        val first = retryNotice(1L).copy(targetMessageId = "user-1")
        enqueue(first)

        viewModel.dismissChatNoticeCard(first.id)

        val remaining = viewModel.noticeQueue.single()
        assertTrue(remaining.cardDismissed)
        assertEquals("Please retry this", remaining.retryText)
        assertEquals("user-1", remaining.targetMessageId)
    }

    @Test
    fun `retryChatNotice with blank draft resends through the send path`() =
        runTest {
            enqueue(retryNotice(1L))

            viewModel.retryChatNotice(1L)
            advanceTimeBy(ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
            advanceUntilIdle()

            assertEquals(1, chatUseCases.submitPromptUseCase.calls.size)
            assertEquals(
                "Please retry this",
                chatUseCases.submitPromptUseCase.calls.single().message.content.text,
            )
            assertTrue(viewModel.noticeQueue.isEmpty())
        }

    @Test
    fun `retryChatNotice with non-blank draft does not send and preserves the draft`() =
        runTest {
            enqueue(retryNotice(1L))
            viewModel.onInputChange("my in-progress draft")

            viewModel.retryChatNotice(1L)
            advanceUntilIdle()

            assertTrue(chatUseCases.submitPromptUseCase.calls.isEmpty())
            assertEquals("my in-progress draft", harness.chatInputCoordinator.inputText.value)
            assertTrue(viewModel.noticeQueue.isEmpty())
        }

    @Test
    fun `createNewChat clears the notice queue`() {
        enqueue(retryNotice(1L))

        viewModel.createNewChat()

        assertTrue(viewModel.noticeQueue.isEmpty())
    }
}
