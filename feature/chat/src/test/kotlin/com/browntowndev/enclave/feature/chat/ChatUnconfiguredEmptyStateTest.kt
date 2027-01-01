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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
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
    fun `unconfigured defaults expose false isChatModelConfigured and block onSendMessage`() =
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

            assertEquals(false, viewModel.uiState.value.isChatModelConfigured)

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

            assertEquals(false, viewModel.uiState.value.isChatModelConfigured)

            currentDisplayName = "Gemma 4 E4B"
            defaultModelsFlow.value =
                listOf(
                    DefaultModelAssignment(
                        modelType = ModelType.DEFAULT,
                        localConfigId = LocalModelConfigurationId("local-fast"),
                    ),
                )
            advanceUntilIdle()

            assertEquals(true, viewModel.uiState.value.isChatModelConfigured)
            assertEquals("Gemma 4 E4B", viewModel.uiState.value.selectedModeModelName)

            defaultModelsFlow.value = emptyList()
            advanceUntilIdle()
            assertEquals(false, viewModel.uiState.value.isChatModelConfigured)

            currentDisplayName = "Grok 4"
            defaultModelsFlow.value =
                listOf(
                    DefaultModelAssignment(
                        modelType = ModelType.DEFAULT,
                        apiConfigId = ApiModelConfigurationId("api-fast"),
                    ),
                )
            advanceUntilIdle()

            assertEquals(true, viewModel.uiState.value.isChatModelConfigured)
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

            assertEquals(false, viewModel.uiState.value.isChatModelConfigured)

            viewModel.chatModelAssignment.onModelOverrideSelected(
                com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Api("api-1"),
            )
            advanceUntilIdle()

            assertEquals(true, viewModel.uiState.value.isChatModelConfigured)
            assertEquals(ChatModeUi.OTHER, viewModel.uiState.value.selectedMode)
            assertEquals("API model", viewModel.uiState.value.selectedModeModelName)
            collectJob.cancel()
        }

    @Test
    fun `fresh view model exposes null isChatModelConfigured before collection`() =
        runTest {
            val defaultModelsFlow = MutableStateFlow<List<DefaultModelAssignment>>(emptyList())
            val viewModel = createTestSubject(defaultModelsFlow)

            // WhileSubscribed stateIn keeps the initial value until a collector arrives.
            assertEquals(null, viewModel.uiState.value.isChatModelConfigured)

            val collectJob = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()
            assertEquals(false, viewModel.uiState.value.isChatModelConfigured)
            collectJob.cancel()
        }
}
