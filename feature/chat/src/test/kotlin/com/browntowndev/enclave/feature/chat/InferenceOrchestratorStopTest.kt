package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.core.testing.FakeLoggingPort

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.application.usecase.chat.ChatTurnTiming
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class InferenceOrchestratorStopTest {
    private val testDispatcher = StandardTestDispatcher()

    @RegisterExtension
    @JvmField
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private lateinit var chatUseCases: FakeChatUseCases
    private lateinit var settingsUseCases: FakeChatSettingsUseCases
    private lateinit var cancelInferenceUseCase: FakeCancelInferenceUseCase
    private lateinit var chatRepository: FakeChatPort
    private lateinit var turnStore: FakeActiveChatTurnSnapshotPort
    private lateinit var orchestrator: InferenceOrchestrator
    private lateinit var applicationScope: CoroutineScope

    @BeforeEach
    fun setUp() {
        applicationScope = CoroutineScope(SupervisorJob() + testDispatcher)
        chatUseCases = FakeChatUseCases()
        settingsUseCases = FakeChatSettingsUseCases()
        cancelInferenceUseCase = FakeCancelInferenceUseCase()
        chatRepository = FakeChatPort()
        turnStore = FakeActiveChatTurnSnapshotPort()

        val errorHandler = FakeViewModelErrorHandler()

        orchestrator =
            InferenceOrchestrator(
                chatUseCases = chatUseCases,
                settingsUseCases = settingsUseCases,
                cancelInferenceUseCase = cancelInferenceUseCase,
                activeChatTurnSnapshotUseCase = com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase(turnStore),
                updateChatMessageUseCase = com.browntowndev.enclave.application.usecase.chat.UpdateChatMessageUseCase(chatRepository),
                errorHandler = errorHandler,
                savedStateHandle = SavedStateHandle(),
                stopPipelineUseCase = com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase(FakePipelineExecutorPort()),
                applicationScope = applicationScope,
                loggingPort = FakeLoggingPort(),
            )

        mockSubmitPrompt(
            chatUseCases = chatUseCases,
            userMessageId = MessageId("user-stop-1"),
            chatId = ChatId("chat-stop-1"),
        )
        chatUseCases.generateChatResponseUseCase.flow =
            flow {
                awaitCancellation()
            }
    }

    @Test
    @DisplayName("stopInference cancels generation, calls cancel use case, and persists final content")
    fun stopInferenceHappyPath() =
        runTest(testDispatcher) {
            launch {
                orchestrator.sendMessage(
                    scope = this,
                    input = "Hello",
                    responseMode = ChatResponseMode.Thinking,
                    selectedImageUris = emptyList(),
                    fileAttachments = emptyList(),
                    initialChatId = null,
                    onInputCleared = {},
                )
            }
            advanceTimeBy(ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
            advanceUntilIdle()

            val turnKey =
                checkNotNull(orchestrator.requestedTurnKey.value) {
                    "Send pipeline must register an active turn before stop"
                }
            turnStore.publish(
                turnKey,
                com.browntowndev.enclave.domain.model.chat.AccumulatedMessages(
                    messages =
                        mapOf(
                            turnKey.assistantMessageId to
                                com.browntowndev.enclave.domain.model.chat.MessageSnapshot(
                                    messageId = turnKey.assistantMessageId,
                                    modelType = com.browntowndev.enclave.domain.model.inference.ModelType.THINKING,
                                    content = "Partial answer",
                                    thinkingRaw = "",
                                    thinkingDurationSeconds = 0L,
                                    thinkingStartTime = 0L,
                                    thinkingEndTime = 0L,
                                    messageState = MessageState.GENERATING,
                                    isComplete = false,
                                    transcriptSegments = emptyList(),
                                ),
                        ),
                ),
            )

            orchestrator.stopInference(
                scope = this,
                activeTurnKey = turnKey,
                finalContent = "Partial answer",
            )
            advanceUntilIdle()

            assertEquals(2, cancelInferenceUseCase.callCount)
            assertTrue(
                chatRepository.updateMessageContentCalls.contains(
                    turnKey.assistantMessageId to "Partial answer",
                ),
            )
            assertTrue(
                chatRepository.updateMessageStateCalls.contains(
                    turnKey.assistantMessageId to MessageState.COMPLETE,
                ),
            )
            assertNull(turnStore.getSnapshot(turnKey))
            assertNull(orchestrator.requestedTurnKey.value)
        }
}
