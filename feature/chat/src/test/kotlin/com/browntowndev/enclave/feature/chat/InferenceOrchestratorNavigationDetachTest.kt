package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.core.testing.FakeLoggingPort

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.util.ChatTurnTiming
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("InferenceOrchestrator navigation detach")
class InferenceOrchestratorNavigationDetachTest {
    private val turnSessionRegistry = com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry()
    private val testDispatcher = StandardTestDispatcher()

    @RegisterExtension
    @JvmField
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private lateinit var chatUseCases: FakeChatUseCases
    private lateinit var cancelInferenceUseCase: FakeCancelInferenceUseCase
    private lateinit var orchestrator: InferenceOrchestrator
    private lateinit var applicationScope: CoroutineScope

    @BeforeEach
    fun setUp() {
        chatUseCases = FakeChatUseCases()
        cancelInferenceUseCase = FakeCancelInferenceUseCase()
        applicationScope = CoroutineScope(SupervisorJob() + testDispatcher)

        val settingsUseCases = FakeChatSettingsUseCases()

        val errorHandler = FakeViewModelErrorHandler()

        orchestrator =
            InferenceOrchestrator(
                chatUseCases = chatUseCases,
                settingsUseCases = settingsUseCases,
                cancelInferenceUseCase = cancelInferenceUseCase,
                activeChatTurnSnapshotUseCase = com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase(FakeActiveChatTurnSnapshotPort()),
                requestTurnCancelUseCase = com.browntowndev.enclave.application.usecase.chat.RequestTurnCancelUseCase(turnSessionRegistry),
                reconcileDeadTurnsUseCase = com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase(
                    FakeChatPort(),
                    turnSessionRegistry,
                    com.browntowndev.enclave.application.usecase.chat.MemoryTurnSteerPort(),
                    com.browntowndev.enclave.application.usecase.chat.NoopSteerHandoffWriter,
                ),
                errorHandler = errorHandler,
                savedStateHandle = SavedStateHandle(),
                loggingPort = com.browntowndev.enclave.core.logging.NoOpLoggingPort,
                stopPipelineUseCase = com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase(FakePipelineExecutorPort()),
                applicationScope = applicationScope,
            )

        mockSubmitPrompt(
            chatUseCases = chatUseCases,
            userMessageId = MessageId("user-nav-1"),
            chatId = ChatId("chat-nav-1"),
        )
    }

    @Test
    @DisplayName("SC-NAV-01 — detachOnViewModelCleared leaves active inference running")
    fun detachOnViewModelClearedLeavesActiveInferenceRunning() =
        runTest(testDispatcher) {
            val generationStarted = CompletableDeferred<Unit>()
            val generationCancelled = CompletableDeferred<Unit>()

            chatUseCases.generateChatResponseUseCase.flow =
                flow {
                    generationStarted.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        generationCancelled.complete(Unit)
                    }
                }

            val viewModelScope = CoroutineScope(SupervisorJob() + testDispatcher)
            launch {
                orchestrator.sendMessage(
                    scope = viewModelScope,
                    input = "Hello",
                    responseMode = ChatResponseMode.Default,
                    selectedImageUris = emptyList(),
                    fileAttachments = emptyList(),
                    initialChatId = null,
                    onInputCleared = {},
                )
            }
            advanceTimeBy(ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
            advanceUntilIdle()
            generationStarted.await()

            assertEquals(0, cancelInferenceUseCase.callCount)

            orchestrator.detachOnViewModelCleared()
            advanceUntilIdle()

            assertEquals(0, cancelInferenceUseCase.callCount)
            assertFalse(
                generationCancelled.isCompleted,
                "Inference must survive ChatViewModel clear / navigation detach",
            )

            orchestrator.stopInference(scope = this)
            advanceUntilIdle()
        }
}
