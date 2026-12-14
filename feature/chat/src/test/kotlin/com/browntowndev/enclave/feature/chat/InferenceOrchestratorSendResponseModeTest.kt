package com.browntowndev.enclave.feature.chat
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.application.usecase.chat.ChatTurnTiming
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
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
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class InferenceOrchestratorSendResponseModeTest {
    private val testDispatcher = StandardTestDispatcher()

    @RegisterExtension
    @JvmField
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private lateinit var chatUseCases: FakeChatUseCases
    private lateinit var settingsUseCases: FakeChatSettingsUseCases
    private lateinit var orchestrator: InferenceOrchestrator
    private lateinit var errorHandler: RecordingErrorHandler
    private lateinit var applicationScope: CoroutineScope

    @BeforeEach
    fun setUp() {
        applicationScope = CoroutineScope(SupervisorJob() + testDispatcher)
        errorHandler = RecordingErrorHandler()
        chatUseCases = FakeChatUseCases()
        settingsUseCases = FakeChatSettingsUseCases()
        mockSubmitPrompt(chatUseCases)

        orchestrator =
            InferenceOrchestrator(
                chatUseCases = chatUseCases,
                settingsUseCases = settingsUseCases,
                cancelInferenceUseCase = FakeCancelInferenceUseCase(),
                activeChatTurnSnapshotUseCase = com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase(FakeActiveChatTurnSnapshotPort()),
                updateChatMessageUseCase = com.browntowndev.enclave.application.usecase.chat.UpdateChatMessageUseCase(FakeChatPort()),
                errorHandler = errorHandler,
                savedStateHandle = SavedStateHandle(),
                stopPipelineUseCase = com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase(FakePipelineExecutorPort()),
                applicationScope = applicationScope,
                loggingPort = FakeLoggingPort(),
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
    @DisplayName("S06b — FAST mode produces ChatResponseMode.Fast, never carries override")
    fun s06b_fastModeProducesFastResponseMode() =
        runTest(testDispatcher) {
            chatUseCases.generateChatResponseUseCase.flow = flowOf()

            launch {
                orchestrator.sendMessage(
                    scope = this,
                    input = "Hi",
                    responseMode = ChatResponseMode.Fast,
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
            assertEquals(ChatResponseMode.Fast, generation.responseMode)
        }

    private class RecordingErrorHandler : ViewModelErrorHandler {
        private val _errorEvents = MutableSharedFlow<String>()
        override val errorEvents: SharedFlow<String> = _errorEvents
        val handledErrors = mutableListOf<Throwable>()

        override fun handleError(request: ViewModelErrorRequest) {
            request.cause?.let { handledErrors += it }
        }

        override fun coroutineExceptionHandler(
            operationName: String,
            devMessage: String,
            userMessage: String,
            classification: FailureClassification,
            errorType: OperationErrorType?,
        ): CoroutineExceptionHandler =
            CoroutineExceptionHandler { _: CoroutineContext, throwable: Throwable ->
                handleError(
                    ViewModelErrorRequest(
                        operationName = operationName,
                        classification = classification,
                        userMessage = userMessage,
                        cause = throwable,
                        errorType = errorType,
                        devMessage = devMessage,
                    ),
                )
            }
    }
}
