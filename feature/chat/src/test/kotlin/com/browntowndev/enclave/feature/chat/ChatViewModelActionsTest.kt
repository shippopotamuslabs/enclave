package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.R
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class ChatViewModelActionsTest {
    /**
     * Per-model-type [ActiveModelProviderPort] fake: [configurationsByType] wins over the
     * fallback [configuration], mirroring the per-type MockK stubs this replaces (ENC-28).
     */
    private class PerTypeActiveModelProvider : ActiveModelProviderPort {
        var configuration: ActiveModelConfiguration? = null
        val configurationsByType = mutableMapOf<ModelType, ActiveModelConfiguration?>()
        var overrideConfiguration: ActiveModelConfiguration? = null
        val requestedModelTypes = mutableListOf<ModelType>()

        override suspend fun getActiveConfiguration(modelType: ModelType): ActiveModelConfiguration? {
            requestedModelTypes += modelType
            return if (configurationsByType.containsKey(modelType)) {
                configurationsByType[modelType]
            } else {
                configuration
            }
        }

        override suspend fun getActiveConfigurationByOverride(override: ChatModelOverride): ActiveModelConfiguration? =
            overrideConfiguration
    }

    private val settingsUseCases = FakeChatSettingsUseCases()
    private val chatUseCases = FakeChatUseCases()
    private val stageImageAttachmentUseCase = FakeStageImageAttachmentUseCase()
    private val cancelInferenceUseCase = FakeCancelInferenceUseCase()
    private val inferenceLockManager = FakeInferenceLockManager()
    private val toolExecutionEventPort = FakeToolExecutionEventPort()
    private val modelDisplayNamesUseCase = FakeGetModelDisplayNameUseCase()
    private val errorHandler = FakeViewModelErrorHandler()
    private val activeChatTurnStore = FakeActiveChatTurnSnapshotPort()
    private val playbackController = FakeTtsPlaybackController()
    private val studioRepository = FakeStudioPort()
    private val activeModelProvider = PerTypeActiveModelProvider()
    private val shareChatUseCase = FakeShareChatUseCase()
    private val chatRepository = FakeChatPort()
    private val exportArtifactDocumentsUseCase = FakeExportArtifactDocumentsUseCase()

    private lateinit var chatViewModel: ChatViewModel
    private lateinit var defaultModelsFlow: MutableStateFlow<List<DefaultModelAssignment>>

    @BeforeEach
    fun setUp() {
        val visionConfig =
            ActiveModelConfiguration(
                modelId = "test-model",
                id = ApiModelConfigurationId("vision-api-config"),
                isLocal = false,
                name = "Vision API",
                systemPrompt = "Describe images briefly.",
                reasoningEffort = null,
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
        activeModelProvider.configuration = visionConfig
        activeModelProvider.overrideConfiguration = null

        defaultModelsFlow = MutableStateFlow(emptyList())
        settingsUseCases.assignments.getDefaultModels.flow = defaultModelsFlow

        chatViewModel =
            ChatViewModelTestSupport.createViewModel(
                settingsUseCases = settingsUseCases,
                chatUseCases = chatUseCases,
                savedStateHandle = SavedStateHandle(),
                cancelInferenceUseCase = cancelInferenceUseCase,
                inferenceLockManager = inferenceLockManager,
                modelDisplayNamesUseCase = modelDisplayNamesUseCase,
                activeModelProvider = activeModelProvider,
                toolExecutionEventPort = toolExecutionEventPort,
                errorHandler = errorHandler,
                activeChatTurnSnapshotPort = activeChatTurnStore,
                playbackController = playbackController,
                studioRepository = studioRepository,
                shareChatUseCase = shareChatUseCase,
                chatRepository = chatRepository,
                exportArtifactDocumentsUseCase = exportArtifactDocumentsUseCase,
                stageImageAttachmentUseCase = stageImageAttachmentUseCase,
            )
    }

    @Test
    fun `onInputChange updates inputText in uiState`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            chatViewModel.chatInputActions.onInputChange("Hello world")
            runCurrent()

            assertEquals("Hello world", chatViewModel.uiState.value.inputText)
            collectJob.cancel()
        }

    @Test
    fun `onEditMessage updates inputText`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            chatViewModel.chatInputActions.onEditMessage("Edited message")
            runCurrent()

            assertEquals("Edited message", chatViewModel.uiState.value.inputText)
            collectJob.cancel()
        }

    @Test
    fun `onModeChange updates selectedMode`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            assertEquals(ChatModeUi.DEFAULT, chatViewModel.uiState.value.selectedMode)

            chatViewModel.chatInputActions.onModeChange(ChatModeUi.COUNCIL)
            runCurrent()

            assertEquals(ChatModeUi.COUNCIL, chatViewModel.uiState.value.selectedMode)
            collectJob.cancel()
        }

    @Test
    fun `onModeChange to COUNCIL clears selected image when photo not enabled for crew`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            // First, set an image
            chatViewModel.chatInputActions.onImagesSelected(listOf("test-uri"))
            runCurrent()

            // Switch to COUNCIL mode - photo attachment should be disabled for crew without API vision
            activeModelProvider.configurationsByType[ModelType.VISION] = null
            chatViewModel.chatInputActions.onModeChange(ChatModeUi.COUNCIL)
            advanceUntilIdle()

            // Photo attachment should be disabled, so images should be cleared
            assertTrue(
                chatViewModel.uiState.value.selectedImageUris
                    .isEmpty(),
            )
            collectJob.cancel()
        }

    @Test
    fun `onImagesSelected updates selectedImageUris when photo attachment enabled`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            chatViewModel.chatInputActions.onImagesSelected(listOf("content://image"))
            advanceUntilIdle()

            assertEquals(listOf("content://image"), chatViewModel.uiState.value.selectedImageUris)
            collectJob.cancel()
        }

    @Test
    fun `onImagesSelected with empty list does not clear selectedImageUris`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            chatViewModel.chatInputActions.onImagesSelected(listOf("content://image"))
            advanceUntilIdle()

            chatViewModel.chatInputActions.onImagesSelected(emptyList())
            runCurrent()

            assertFalse(
                chatViewModel.uiState.value.selectedImageUris
                    .isEmpty(),
            )
            assertEquals(listOf("content://image"), chatViewModel.uiState.value.selectedImageUris)
            collectJob.cancel()
        }

    @Test
    fun `clearSelectedImages clears selectedImageUris`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            chatViewModel.chatInputActions.onImagesSelected(listOf("content://image"))
            advanceUntilIdle()
            assertEquals(listOf("content://image"), chatViewModel.uiState.value.selectedImageUris)

            chatViewModel.chatInputActions.clearSelectedImages()
            runCurrent()
            assertTrue(
                chatViewModel.uiState.value.selectedImageUris
                    .isEmpty(),
            )
            collectJob.cancel()
        }

    @Test
    fun `clearSelectedFile clears fileName and fileText`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            val metadata =
                com.browntowndev.enclave.application.port.media
                    .FileAttachmentMetadata("test.txt", "text/plain", "content")
            chatUseCases.processFileAttachmentUseCase.result = metadata
            chatViewModel.chatInputActions.onFileSelected("content://file")
            advanceUntilIdle()
            assertEquals("test.txt", chatViewModel.uiState.value.selectedFileName)

            chatViewModel.chatInputActions.clearSelectedFile()
            runCurrent()
            assertNull(chatViewModel.uiState.value.selectedFileName)
            collectJob.cancel()
        }

    @Test
    fun `stopGeneration does not cancel when not generating`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            // Not in generating state, so stopGeneration should be a no-op
            assertFalse(chatViewModel.uiState.value.isGenerating)
            chatViewModel.chatGenerationActions.stopGeneration()
            runCurrent()

            // cancelInferenceUseCase should NOT be called since we're not generating
            assertEquals(0, cancelInferenceUseCase.callCount)
            collectJob.cancel()
        }

    @Test
    fun `createNewChat resets state`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            chatViewModel.chatInputActions.onInputChange("Some text")
            runCurrent()
            assertEquals("Some text", chatViewModel.uiState.value.inputText)

            chatViewModel.chatGenerationActions.createNewChat()
            runCurrent()

            assertEquals("", chatViewModel.uiState.value.inputText)
            assertTrue(
                chatViewModel.uiState.value.selectedImageUris
                    .isEmpty(),
            )
            assertNull(chatViewModel.uiState.value.chatId)
            collectJob.cancel()
        }

    @Test
    fun `uiState isGlobalInferenceBlocked reflects lock manager`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            assertFalse(chatViewModel.uiState.value.isGlobalInferenceBlocked)
            collectJob.cancel()
        }

    @Test
    fun `uiState isGlobalInferenceBlocked true when inference blocked`() =
        runTest {
            inferenceLockManager.isInferenceBlocked.value = true

            chatViewModel =
                ChatViewModelTestSupport.createViewModel(
                    settingsUseCases = settingsUseCases,
                    chatUseCases = chatUseCases,
                    savedStateHandle = SavedStateHandle(),
                    cancelInferenceUseCase = cancelInferenceUseCase,
                    inferenceLockManager = inferenceLockManager,
                    modelDisplayNamesUseCase = modelDisplayNamesUseCase,
                    activeModelProvider = activeModelProvider,
                    toolExecutionEventPort = toolExecutionEventPort,
                    errorHandler = errorHandler,
                    activeChatTurnSnapshotPort = activeChatTurnStore,
                    playbackController = playbackController,
                    studioRepository = studioRepository,
                    shareChatUseCase = shareChatUseCase,
                    chatRepository = chatRepository,
                    exportArtifactDocumentsUseCase = exportArtifactDocumentsUseCase,
                    stageImageAttachmentUseCase = stageImageAttachmentUseCase,
                )

            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            assertTrue(chatViewModel.uiState.value.isGlobalInferenceBlocked)
            collectJob.cancel()
        }

    @Test
    fun `initial state has DEFAULT mode selected`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            assertEquals(ChatModeUi.DEFAULT, chatViewModel.uiState.value.selectedMode)
            collectJob.cancel()
        }

    @Test
    fun `onFileSelected with null clears file state`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            chatViewModel.chatInputActions.onFileSelected(null)
            runCurrent()

            assertNull(chatViewModel.uiState.value.selectedFileName)
            collectJob.cancel()
        }

    @Test
    fun `onInputChange with empty string clears input`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            chatViewModel.chatInputActions.onInputChange("Hello")
            runCurrent()
            assertEquals("Hello", chatViewModel.uiState.value.inputText)

            chatViewModel.chatInputActions.onInputChange("")
            runCurrent()
            assertEquals("", chatViewModel.uiState.value.inputText)
            collectJob.cancel()
        }

    @Test
    fun `onModeChange to DEFAULT preserves photo attachment`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            // DEFAULT should allow photos when vision is available
            chatViewModel.chatInputActions.onModeChange(ChatModeUi.DEFAULT)
            advanceUntilIdle()

            // Photo attachment should still be enabled since activeModelProvider returns multimodal config
            assertTrue(chatViewModel.uiState.value.isPhotoAttachmentEnabled)
            collectJob.cancel()
        }

    @Test
    fun `onModeChange to COUNCIL disables photo when no API vision model`() =
        runTest {
            // No vision API model configured
            activeModelProvider.configurationsByType[ModelType.VISION] = null

            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            chatViewModel.chatInputActions.onModeChange(ChatModeUi.COUNCIL)
            advanceUntilIdle()

            assertFalse(chatViewModel.uiState.value.isPhotoAttachmentEnabled)
            collectJob.cancel()
        }

    @Test
    fun `onImagesSelected clears images when photo attachment is disabled`() =
        runTest {
            // No vision model configured
            activeModelProvider.configuration = null

            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            chatViewModel.chatInputActions.onImagesSelected(listOf("content://image"))
            advanceUntilIdle()

            // Images should be cleared since photo attachment is disabled
            assertTrue(
                chatViewModel.uiState.value.selectedImageUris
                    .isEmpty(),
            )
            collectJob.cancel()
        }

    @Test
    fun `removeImage removes only the matching staged uri`() =
        runTest {
            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            stageImageAttachmentUseCase.result = "staged://keep"
            chatViewModel.chatInputActions.onImagesSelected(listOf("content://keep"))
            advanceUntilIdle()
            stageImageAttachmentUseCase.result = "staged://drop"
            chatViewModel.chatInputActions.onImagesSelected(listOf("content://drop"))
            advanceUntilIdle()
            assertEquals(
                listOf("staged://keep", "staged://drop"),
                chatViewModel.uiState.value.selectedImageUris,
            )

            chatViewModel.chatInputActions.removeImage("staged://drop")
            runCurrent()

            assertEquals(listOf("staged://keep"), chatViewModel.uiState.value.selectedImageUris)
            collectJob.cancel()
        }

    @Test
    fun `onModeChange trims staged images when policy maxItems shrinks`() =
        runTest {
            val apiVision =
                ActiveModelConfiguration(
                    modelId = "api-vision",
                    id =
                        com.browntowndev.enclave.domain.model.config
                            .ApiModelConfigurationId("vision"),
                    isLocal = false,
                    name = "API Vision",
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
                    apiProvider = com.browntowndev.enclave.domain.model.inference.ApiProvider.OPENAI,
                )
            val localThinking =
                apiVision.copy(
                    id =
                        com.browntowndev.enclave.domain.model.config
                            .ApiModelConfigurationId("local-thinking"),
                    isLocal = true,
                    modelId = "local-thinking",
                )
            activeModelProvider.configuration = null
            // ENC-1270: DEFAULT resolves the DEFAULT slot. Start with the API
            // vision config there (20-item cap), then swap in the local
            // config (1-item cap) before re-selecting DEFAULT to force a trim.
            activeModelProvider.configurationsByType[ModelType.DEFAULT] = apiVision
            activeModelProvider.configurationsByType[ModelType.VISION] = apiVision

            val collectJob = backgroundScope.launch { chatViewModel.uiState.collect { } }
            runCurrent()

            stageImageAttachmentUseCase.result = "staged://one"
            chatViewModel.chatInputActions.onImagesSelected(listOf("content://one"))
            advanceUntilIdle()
            stageImageAttachmentUseCase.result = "staged://two"
            chatViewModel.chatInputActions.onImagesSelected(listOf("content://two"))
            advanceUntilIdle()
            assertEquals(2, chatViewModel.uiState.value.selectedImageUris.size)

            activeModelProvider.configurationsByType[ModelType.DEFAULT] = localThinking
            chatViewModel.chatInputActions.onModeChange(ChatModeUi.DEFAULT)
            advanceUntilIdle()

            assertEquals(1, chatViewModel.uiState.value.selectedImageUris.size)
            assertEquals(
                "staged://one",
                chatViewModel.uiState.value.selectedImageUris
                    .single(),
            )
            collectJob.cancel()
        }

    @Test
    fun `S08 — createNewChat clears model override`() =
        runTest {
            val harness =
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
                    activeChatTurnSnapshotPort = activeChatTurnStore,
                    playbackController = playbackController,
                    studioRepository = studioRepository,
                    shareChatUseCase = shareChatUseCase,
                    chatRepository = chatRepository,
                    exportArtifactDocumentsUseCase = exportArtifactDocumentsUseCase,
                    stageImageAttachmentUseCase = stageImageAttachmentUseCase,
                )
            val coordinator = harness.chatInputCoordinator
            val override =
                ChatModelOverride.Api(
                    configId = ApiModelConfigurationId("api-grok-beta"),
                    displayName = "Grok Beta",
                )
            coordinator.onModelOverrideSelected(override)
            coordinator.onModeChange(ChatModeUi.OTHER)

            val collectJob = backgroundScope.launch { harness.viewModel.uiState.collect { } }
            runCurrent()

            harness.viewModel.chatGenerationActions.createNewChat()
            runCurrent()

            assertNull(coordinator.selectedModelOverride.value)
            assertNotEquals(ChatModeUi.OTHER, coordinator.selectedMode.value)
            collectJob.cancel()
        }

    @Test
    fun `S09 — onModeChange to DEFAULT clears model override`() =
        runTest {
            val harness =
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
                    activeChatTurnSnapshotPort = activeChatTurnStore,
                    playbackController = playbackController,
                    studioRepository = studioRepository,
                    shareChatUseCase = shareChatUseCase,
                    chatRepository = chatRepository,
                    exportArtifactDocumentsUseCase = exportArtifactDocumentsUseCase,
                    stageImageAttachmentUseCase = stageImageAttachmentUseCase,
                )
            val coordinator = harness.chatInputCoordinator
            val override =
                ChatModelOverride.Api(
                    configId = ApiModelConfigurationId("api-grok-beta"),
                    displayName = "Grok Beta",
                )
            coordinator.onModelOverrideSelected(override)
            coordinator.onModeChange(ChatModeUi.OTHER)

            val collectJob = backgroundScope.launch { harness.viewModel.uiState.collect { } }
            runCurrent()

            harness.viewModel.chatInputActions.onModeChange(ChatModeUi.DEFAULT)
            runCurrent()

            assertNull(coordinator.selectedModelOverride.value)
            assertEquals(ChatModeUi.DEFAULT, coordinator.selectedMode.value)
            collectJob.cancel()
        }

    @Test
    fun `S02 — onOtherClick sets isModelOverrideSheetVisible to true`() =
        runTest {
            val harness =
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
                    activeChatTurnSnapshotPort = activeChatTurnStore,
                    playbackController = playbackController,
                    studioRepository = studioRepository,
                    shareChatUseCase = shareChatUseCase,
                    chatRepository = chatRepository,
                    exportArtifactDocumentsUseCase = exportArtifactDocumentsUseCase,
                    stageImageAttachmentUseCase = stageImageAttachmentUseCase,
                )

            val collectJob = backgroundScope.launch { harness.viewModel.uiState.collect { } }
            runCurrent()

            assertFalse(harness.viewModel.uiState.value.isModelOverrideSheetVisible)

            harness.viewModel.chatModelAssignment.onOtherClick()
            runCurrent()

            assertTrue(harness.viewModel.uiState.value.isModelOverrideSheetVisible)
            collectJob.cancel()
        }

    @Test
    fun `S07 — setDefaultModel is never called when override is selected`() =
        runTest {
            val harness =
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
                    activeChatTurnSnapshotPort = activeChatTurnStore,
                    playbackController = playbackController,
                    studioRepository = studioRepository,
                    shareChatUseCase = shareChatUseCase,
                    chatRepository = chatRepository,
                    exportArtifactDocumentsUseCase = exportArtifactDocumentsUseCase,
                    stageImageAttachmentUseCase = stageImageAttachmentUseCase,
                )

            val collectJob = backgroundScope.launch { harness.viewModel.uiState.collect { } }
            runCurrent()

            harness.viewModel.chatModelAssignment.onModelOverrideSelected(
                com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Api("api-grok-beta"),
            )
            runCurrent()

            assertTrue(
                settingsUseCases.assignments.setDefaultModel.calls
                    .isEmpty(),
            )
            collectJob.cancel()
        }

    @Test
    fun `ENC-1034 — onModelOverrideSelected with Provided sets chat Provided override and sheet exposes provided assets`() =
        runTest {
            chatUseCases.getChatCapablePresetsUseCase.flow =
                kotlinx.coroutines.flow.flowOf(
                    com.browntowndev.enclave.application.usecase.chat.ChatCapablePresets(
                        localAssets = emptyList(),
                        apiAssets = emptyList(),
                        providedAssets =
                            listOf(
                                com.browntowndev.enclave.domain.model.config.ProvidedRosterModel(
                                    modelId = "openai/gpt-5",
                                    displayName = "OpenAI: GPT-5",
                                    isMultimodal = true,
                                    contextLength = 0,
                                    promptUsdPerMillion = 0.0,
                                    completionUsdPerMillion = 0.0,
                                    supportsReasoning = false,
                                ),
                            ),
                    ),
                )
            val harness =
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
                    activeChatTurnSnapshotPort = activeChatTurnStore,
                    playbackController = playbackController,
                    studioRepository = studioRepository,
                    shareChatUseCase = shareChatUseCase,
                    chatRepository = chatRepository,
                    exportArtifactDocumentsUseCase = exportArtifactDocumentsUseCase,
                    stageImageAttachmentUseCase = stageImageAttachmentUseCase,
                )

            val collectJob = backgroundScope.launch { harness.viewModel.uiState.collect { } }
            runCurrent()
            advanceUntilIdle()

            assertEquals(
                listOf("openai/gpt-5"),
                harness.viewModel.uiState.value.modelOverrideSheetProvidedAssets.map { it.modelId },
            )

            harness.viewModel.chatModelAssignment.onModelOverrideSelected(
                com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Provided("openai/gpt-5"),
            )
            runCurrent()

            assertEquals(
                ChatModelOverride.Provided(
                    configId =
                        com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId("openai/gpt-5"),
                    displayName = "OpenAI: GPT-5",
                ),
                harness.chatInputCoordinator.selectedModelOverride.value,
            )
            assertEquals(
                com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Provided("openai/gpt-5"),
                harness.viewModel.uiState.value.modelOverrideSheetSelectedSelection,
            )
            collectJob.cancel()
        }

    @Test
    fun `pendingOutboundToolConfirmation exposes request and resolves approve or deny`() =
        runTest {
            val confirmationPort =
                object : com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort {
                    val flow =
                        MutableStateFlow<com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest?>(null)
                    override val pendingRequest = flow
                    val resolvedDecisions = mutableListOf<Pair<String, Boolean>>()

                    override suspend fun requestConfirmation(
                        chatId: ChatId?,
                        toolName: String,
                    ): Boolean = false

                    override fun resolve(
                        requestId: String,
                        approved: Boolean,
                    ) {
                        resolvedDecisions += requestId to approved
                        flow.value = null
                    }
                }
            val harness =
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
                    activeChatTurnSnapshotPort = activeChatTurnStore,
                    playbackController = playbackController,
                    studioRepository = studioRepository,
                    shareChatUseCase = shareChatUseCase,
                    chatRepository = chatRepository,
                    exportArtifactDocumentsUseCase = exportArtifactDocumentsUseCase,
                    stageImageAttachmentUseCase = stageImageAttachmentUseCase,
                    outboundToolConfirmationPort = confirmationPort,
                )

            val collectJob = backgroundScope.launch { harness.viewModel.uiState.collect { } }
            runCurrent()
            assertNull(harness.viewModel.uiState.value.pendingOutboundToolConfirmation)

            confirmationPort.flow.value =
                com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest(
                    requestId = "req-1",
                    chatId = ChatId("c1"),
                    toolName = "web_extract",
                )
            runCurrent()
            assertEquals(
                OutboundToolConfirmationUi(requestId = "req-1", toolName = "web_extract"),
                harness.viewModel.uiState.value.pendingOutboundToolConfirmation,
            )

            harness.viewModel.chatGenerationActions.onApproveOutboundToolConfirmation("req-1")
            runCurrent()
            assertNull(harness.viewModel.uiState.value.pendingOutboundToolConfirmation)
            assertEquals(listOf("req-1" to true), confirmationPort.resolvedDecisions)

            harness.viewModel.chatGenerationActions.onDenyOutboundToolConfirmation("req-2")
            assertEquals(listOf("req-1" to true, "req-2" to false), confirmationPort.resolvedDecisions)
            collectJob.cancel()
        }
}
