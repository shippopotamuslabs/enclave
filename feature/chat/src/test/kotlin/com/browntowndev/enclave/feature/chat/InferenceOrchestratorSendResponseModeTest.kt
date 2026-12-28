package com.browntowndev.enclave.feature.chat
import com.browntowndev.enclave.core.testing.FakeLoggingPort

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.util.ChatTurnTiming
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class InferenceOrchestratorSendResponseModeTest {
    private val turnSessionRegistry = com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry()
    private val testDispatcher = StandardTestDispatcher()

    @RegisterExtension
    @JvmField
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private lateinit var chatUseCases: FakeChatUseCases
    private lateinit var settingsUseCases: FakeChatSettingsUseCases
    private lateinit var orchestrator: InferenceOrchestrator
    private lateinit var errorHandler: FakeViewModelErrorHandler
    private lateinit var applicationScope: CoroutineScope

    @BeforeEach
    fun setUp() {
        applicationScope = CoroutineScope(SupervisorJob() + testDispatcher)
        errorHandler = FakeViewModelErrorHandler()
        chatUseCases = FakeChatUseCases()
        settingsUseCases = FakeChatSettingsUseCases()
        mockSubmitPrompt(chatUseCases)

        orchestrator =
            InferenceOrchestrator(
                chatUseCases = chatUseCases,
                settingsUseCases = settingsUseCases,
                cancelInferenceUseCase = FakeCancelInferenceUseCase(),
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
    }

    @Test
    @DisplayName("S06 — generateChatResponse receives ChatResponseMode.Other with override")
    fun s06_overrideThreadedAsOtherResponseMode() =
        runTest(testDispatcher) {
            val override =
                ChatModelOverride.Api(
                    configId = ApiModelConfigurationId("api-grok-beta"),
                    displayName = "Grok Beta",
                )
            val responseMode = ChatResponseMode.Other(modelOverride = override)

            chatUseCases.generateChatResponseUseCase.flow = flowOf()

            launch {
                orchestrator.sendMessage(
                    scope = this,
                    input = "Hi",
                    responseMode = responseMode,
                    selectedImageUris = emptyList(),
                    fileAttachments = emptyList(),
                    initialChatId = null,
                    onInputCleared = {},
                )
            }
            advanceTimeBy(ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
            advanceUntilIdle()

            val generation = chatUseCases.generateChatResponseUseCase.calls.single()
            assertEquals("Hi", generation.prompt)
            assertEquals(responseMode, generation.responseMode)
        }

    @Test
    @DisplayName("S06b — FAST mode produces ChatResponseMode.Default, never carries override")
    fun s06b_fastModeProducesFastResponseMode() =
        runTest(testDispatcher) {
            chatUseCases.generateChatResponseUseCase.flow = flowOf()

            launch {
                orchestrator.sendMessage(
                    scope = this,
                    input = "Hi",
                    responseMode = ChatResponseMode.Default,
                    selectedImageUris = emptyList(),
                    fileAttachments = emptyList(),
                    initialChatId = null,
                    onInputCleared = {},
                )
            }
            advanceTimeBy(ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
            advanceUntilIdle()

            val generation = chatUseCases.generateChatResponseUseCase.calls.single()
            assertEquals("Hi", generation.prompt)
            assertEquals(ChatResponseMode.Default, generation.responseMode)
        }

}
