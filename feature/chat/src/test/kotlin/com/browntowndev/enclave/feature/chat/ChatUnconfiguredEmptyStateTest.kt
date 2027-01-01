package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.application.usecase.chat.GetModelDisplayNameUseCase
import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatUnconfiguredEmptyStateTest {
    private fun createTestSubject(
        defaultModelsFlow: MutableStateFlow<List<DefaultModelAssignment>>,
        chatUseCases: FakeChatUseCases = FakeChatUseCases(),
        modelDisplayNamesUseCase: GetModelDisplayNameUseCase = FakeGetModelDisplayNameUseCase(),
    ): ChatViewModel {
        val settingsUseCases = FakeChatSettingsUseCases()
        settingsUseCases.assignments.getDefaultModels.flow = defaultModelsFlow
        return ChatViewModelTestSupport.createViewModel(
            settingsUseCases = settingsUseCases,
            chatUseCases = chatUseCases,
            savedStateHandle = SavedStateHandle(),
            cancelInferenceUseCase = FakeCancelInferenceUseCase(),
            inferenceLockManager = FakeInferenceLockManager(),
            modelDisplayNamesUseCase = modelDisplayNamesUseCase,
            activeModelProvider = FakeActiveModelProvider(),
            toolExecutionEventPort = FakeToolExecutionEventPort(),
            errorHandler = FakeViewModelErrorHandler(),
            activeChatTurnSnapshotPort = FakeActiveChatTurnSnapshotPort(),
            playbackController = FakeTtsPlaybackController(),
            studioRepository = FakeStudioPort(),
            shareChatUseCase = FakeShareChatUseCase(),
            chatRepository = FakeChatPort(),
            stageImageAttachmentUseCase = FakeStageImageAttachmentUseCase(),
        )
    }

    @Test
    fun `unconfigured defaults expose UNCONFIGURED configuration and block onSendMessage`() =
        runTest {
            val chatUseCases = FakeChatUseCases()
            val defaultModelsFlow =
                MutableStateFlow(
                    listOf(
                        DefaultModelAssignment(modelType = ModelType.TTS, ttsProviderId = TtsProviderId("tts-1")),
                    ),
                )
            val viewModel = createTestSubject(defaultModelsFlow, chatUseCases)
            val collectJob = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()

            assertEquals(ChatModelConfigurationUi.UNCONFIGURED, viewModel.uiState.value.chatModelConfiguration)

            viewModel.chatInputActions.onInputChange("Hello")
            viewModel.chatGenerationActions.onSendMessage()
            advanceUntilIdle()

            assertTrue(chatUseCases.submitPromptUseCase.calls.isEmpty())
            assertEquals("Hello", viewModel.uiState.value.inputText)
            collectJob.cancel()
        }

    @Test
    fun `assigning local or BYOK model in Settings clears unconfigured state without restart`() =
        runTest {
            val defaultModelsFlow = MutableStateFlow<List<DefaultModelAssignment>>(emptyList())
            var currentDisplayName = ""
            val displayNamesUseCase =
                object : GetModelDisplayNameUseCase(FakeActiveModelProvider()) {
                    override suspend fun invoke(modelType: ModelType): ModelDisplayNameResult =
                        if (modelType == ModelType.DEFAULT) {
                            ModelDisplayNameResult.Resolved(currentDisplayName)
                        } else {
                            ModelDisplayNameResult.Resolved("")
                        }
                }
            val viewModel = createTestSubject(defaultModelsFlow, modelDisplayNamesUseCase = displayNamesUseCase)
            val collectJob = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()

            assertEquals(ChatModelConfigurationUi.UNCONFIGURED, viewModel.uiState.value.chatModelConfiguration)

            currentDisplayName = "Gemma 4 E4B"
            defaultModelsFlow.value =
                listOf(
                    DefaultModelAssignment(
                        modelType = ModelType.DEFAULT,
                        localConfigId = LocalModelConfigurationId("local-fast"),
                    ),
                )
            advanceUntilIdle()

            assertEquals(ChatModelConfigurationUi.CONFIGURED, viewModel.uiState.value.chatModelConfiguration)
            assertEquals("Gemma 4 E4B", viewModel.uiState.value.selectedModeModelName)

            defaultModelsFlow.value = emptyList()
            advanceUntilIdle()
            assertEquals(ChatModelConfigurationUi.UNCONFIGURED, viewModel.uiState.value.chatModelConfiguration)

            currentDisplayName = "Grok 4"
            defaultModelsFlow.value =
                listOf(
                    DefaultModelAssignment(
                        modelType = ModelType.DEFAULT,
                        apiConfigId = ApiModelConfigurationId("api-fast"),
                    ),
                )
            advanceUntilIdle()

            assertEquals(ChatModelConfigurationUi.CONFIGURED, viewModel.uiState.value.chatModelConfiguration)
            assertEquals("Grok 4", viewModel.uiState.value.selectedModeModelName)
            collectJob.cancel()
        }

    @Test
    fun `selecting chat model override clears unconfigured state`() =
        runTest {
            val defaultModelsFlow = MutableStateFlow<List<DefaultModelAssignment>>(emptyList())
            val viewModel = createTestSubject(defaultModelsFlow)
            val collectJob = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()

            assertEquals(ChatModelConfigurationUi.UNCONFIGURED, viewModel.uiState.value.chatModelConfiguration)

            viewModel.chatModelAssignment.onModelOverrideSelected(
                com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Api("api-1"),
            )
            advanceUntilIdle()

            assertEquals(ChatModelConfigurationUi.CONFIGURED, viewModel.uiState.value.chatModelConfiguration)
            assertEquals(ChatModeUi.OTHER, viewModel.uiState.value.selectedMode)
            assertEquals("API model", viewModel.uiState.value.selectedModeModelName)
            collectJob.cancel()
        }

    @Test
    fun `fresh view model exposes UNKNOWN configuration before collection`() =
        runTest {
            val defaultModelsFlow = MutableStateFlow<List<DefaultModelAssignment>>(emptyList())
            val viewModel = createTestSubject(defaultModelsFlow)

            // Shared stateIn keeps the initial value until a collector arrives.
            assertEquals(ChatModelConfigurationUi.UNKNOWN, viewModel.uiState.value.chatModelConfiguration)

            val collectJob = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()
            assertEquals(ChatModelConfigurationUi.UNCONFIGURED, viewModel.uiState.value.chatModelConfiguration)
            collectJob.cancel()
        }

    @Test
    fun `uiState resets to UNKNOWN after the unsubscribe timeout`() =
        runTest {
            // Tie Main to the test scheduler. The rule dispatcher has a separate
            // scheduler, so runTest time cannot drive its stop delay.
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val defaultModelsFlow = MutableStateFlow<List<DefaultModelAssignment>>(emptyList())
            val viewModel = createTestSubject(defaultModelsFlow)
            val collectJob = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()

            assertEquals(
                ChatModelConfigurationUi.UNCONFIGURED,
                viewModel.uiState.value.chatModelConfiguration,
            )

            collectJob.cancel()
            advanceTimeBy(5_000L + 1_000L)
            runCurrent()

            assertEquals(
                ChatModelConfigurationUi.UNKNOWN,
                viewModel.uiState.value.chatModelConfiguration,
            )
        }
}
