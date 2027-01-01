package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.feature.chat.delegates.SendMessageRequest


import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.util.ChatTurnTiming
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class InferenceOrchestratorStopTest {
    private val turnSessionRegistry = com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry()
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
                requestTurnCancelUseCase = com.browntowndev.enclave.application.usecase.chat.RequestTurnCancelUseCase(turnSessionRegistry),
                reconcileDeadTurnsUseCase = com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase(
                    chatRepository,
                    turnSessionRegistry,
                    com.browntowndev.enclave.application.usecase.chat.MemoryTurnSteerPort(),
                    com.browntowndev.enclave.application.usecase.chat.NoopSteerHandoffWriter,
                ),
                errorHandler = errorHandler,
                savedStateHandle = SavedStateHandle(),
                stopPipelineUseCase = com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase(FakePipelineExecutorPort()),
                applicationScope = applicationScope,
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
    @DisplayName("stopInference is signal only: no DB writes and no snapshot clear from the UI layer")
    fun stopInferenceHappyPath() =
        runTest(testDispatcher) {
            launch {
                orchestrator.sendMessage(
                    scope = this,
                    request =
                        SendMessageRequest(
                            input = "Hello",
                            responseMode = ChatResponseMode.Default,
                            selectedImageUris = emptyList(),
                            fileAttachments = emptyList(),
                            initialChatId = null,
                        ),
                    onInputCleared = {},
                )
            }
            advanceTimeBy(ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
            advanceUntilIdle()

            val generation = chatUseCases.generateChatResponseUseCase.calls.single()
            val turnKey =
                com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey(
                    generation.chatId,
                    generation.assistantMessageId,
                )
            turnStore.publish(
                turnKey,
                com.browntowndev.enclave.domain.model.chat.AccumulatedMessages(
                    messages =
                        mapOf(
                            turnKey.assistantMessageId to
                                com.browntowndev.enclave.domain.model.chat.MessageSnapshot(
                                    messageId = turnKey.assistantMessageId,
                                    modelType = com.browntowndev.enclave.domain.model.inference.ModelType.DEFAULT,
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
            )
            advanceUntilIdle()

            assertEquals(1, cancelInferenceUseCase.callCount)
            // E9: the UI layer writes no DB rows and clears no snapshot
            // on the stop path; the owning session is the only writer.
            assertTrue(chatRepository.updateMessageContentCalls.isEmpty())
            assertTrue(chatRepository.updateMessageStateCalls.isEmpty())
            assertEquals("Partial answer", turnStore.getSnapshot(turnKey)?.messages?.getValue(turnKey.assistantMessageId)?.content)
        }
}
