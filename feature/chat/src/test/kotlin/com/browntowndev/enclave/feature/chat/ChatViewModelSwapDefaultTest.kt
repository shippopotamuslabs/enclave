package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.application.usecase.chat.ChatCapablePresets
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelSwapDefaultTest {
    private val settingsUseCases = FakeChatSettingsUseCases()
    private val chatUseCases = FakeChatUseCases()
    private val setDefaultModel = FakeSetDefaultModelUseCase()
    private lateinit var viewModel: ChatViewModel
    private lateinit var harness: ChatViewModelTestSupport.Harness

    private fun providedModel(modelId: String, displayName: String) =
        ProvidedRosterModel(
            modelId = modelId,
            displayName = displayName,
            isMultimodal = false,
            contextLength = 8192,
            promptUsdPerMillion = 0.0,
            completionUsdPerMillion = 0.0,
            supportsReasoning = false,
        )

    private fun localAsset() =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("local-1"),
                    huggingFaceModelName = "local/qwen",
                    remoteFileName = "remote.gguf",
                    localFileName = "local.gguf",
                    sha256 = "sha",
                    sizeInBytes = 100,
                    modelFileFormat = ModelFileFormat.GGUF,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId("local-config-1"),
                        localModelId = LocalModelId("local-1"),
                        displayName = "Local Pick",
                        maxTokens = 100,
                        contextWindow = 100,
                        temperature = 0.7,
                        topP = 0.9,
                        topK = 40,
                        repetitionPenalty = 1.1,
                        systemPrompt = "",
                    ),
                ),
        )

    private fun apiAsset() =
        ApiModelAsset(
            credentials =
                ApiCredentials(
                    id = ApiCredentialsId("api-creds-1"),
                    displayName = "API",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "alias",
                ),
            configurations =
                listOf(
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("api-config-1"),
                        apiCredentialsId = ApiCredentialsId("api-creds-1"),
                        modelId = "gpt-4o",
                        displayName = "API Pick",
                    ),
                ),
        )

    @BeforeEach
    fun setUp() {
        chatUseCases.getChatCapablePresetsUseCase.flow =
            flowOf(
                ChatCapablePresets(
                    localAssets = listOf(localAsset()),
                    apiAssets = listOf(apiAsset()),
                    providedAssets = listOf(providedModel("cloud-keep", "Cloud Keep")),
                ),
            )
        harness = createHarnessFor(chatUseCases)
        viewModel = harness.viewModel
    }

    private fun createHarnessFor(useCases: FakeChatUseCases): ChatViewModelTestSupport.Harness =
        ChatViewModelTestSupport.createHarness(
            settingsUseCases = settingsUseCases,
            chatUseCases = useCases,
            savedStateHandle = SavedStateHandle(),
            cancelInferenceUseCase = FakeCancelInferenceUseCase(),
            inferenceLockManager = FakeInferenceLockManager(),
            modelDisplayNamesUseCase = FakeGetModelDisplayNameUseCase(),
            activeModelProvider = FakeActiveModelProvider(),
            toolExecutionEventPort = FakeToolExecutionEventPort(),
            errorHandler = FakeViewModelErrorHandler(),
            activeChatTurnSnapshotPort = FakeActiveChatTurnSnapshotPort(),
            playbackController = FakeTtsPlaybackController(),
            studioRepository = FakeStudioPort(),
            shareChatUseCase = FakeShareChatUseCase(),
            chatRepository = FakeChatPort(),
            exportArtifactDocumentsUseCase = FakeExportArtifactDocumentsUseCase(),
            stageImageAttachmentUseCase = FakeStageImageAttachmentUseCase(),
            setDefaultModelUseCase = setDefaultModel,
        )

    @Test
    fun `picker pick stages swap prompt with right name`() =
        runTest {
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.chatModelAssignment.onModelOverrideSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()

            val prompt = viewModel.uiState.value.pendingSwapDefaultPrompt
            assertEquals("Cloud Keep", prompt?.modelDisplayName)
            assertEquals(
                ChatModelOverride.Provided(ProvidedModelConfigurationId("cloud-keep"), "Cloud Keep"),
                harness.chatInputCoordinator.pendingSwapDefault.value?.override,
            )
            assertEquals(
                "Cloud Keep",
                harness.chatInputCoordinator.selectedModelOverride.value?.displayName,
            )
        }

    @Test
    fun `make-default Yes with provided calls SetDefault with DEFAULT slot`() =
        runTest {
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.chatModelAssignment.onModelOverrideSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()

            viewModel.chatModelAssignment.onConfirmSwapDefault()
            runCurrent()
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        modelType = ModelType.DEFAULT,
                        target = DefaultModelTarget.Provided("cloud-keep"),
                    ),
                ),
                setDefaultModel.calls,
            )
            assertNull(viewModel.uiState.value.pendingSwapDefaultPrompt)
            assertNull(harness.chatInputCoordinator.pendingSwapDefault.value)
        }

    @Test
    fun `make-default Yes with local calls SetDefault with DEFAULT slot`() =
        runTest {
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.chatModelAssignment.onModelOverrideSelected(AssignmentSelection.Local("local-config-1"))
            runCurrent()

            val prompt = viewModel.uiState.value.pendingSwapDefaultPrompt
            assertEquals("Local Pick", prompt?.modelDisplayName)

            viewModel.chatModelAssignment.onConfirmSwapDefault()
            runCurrent()
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        modelType = ModelType.DEFAULT,
                        target = DefaultModelTarget.Local(LocalModelConfigurationId("local-config-1")),
                    ),
                ),
                setDefaultModel.calls,
            )
            assertNull(viewModel.uiState.value.pendingSwapDefaultPrompt)
        }

    @Test
    fun `make-default Yes with api calls SetDefault with DEFAULT slot`() =
        runTest {
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.chatModelAssignment.onModelOverrideSelected(AssignmentSelection.Api("api-config-1"))
            runCurrent()

            val prompt = viewModel.uiState.value.pendingSwapDefaultPrompt
            assertEquals("API Pick", prompt?.modelDisplayName)

            viewModel.chatModelAssignment.onConfirmSwapDefault()
            runCurrent()
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        modelType = ModelType.DEFAULT,
                        target = DefaultModelTarget.Api(ApiModelConfigurationId("api-config-1")),
                    ),
                ),
                setDefaultModel.calls,
            )
            assertNull(viewModel.uiState.value.pendingSwapDefaultPrompt)
        }

    @Test
    fun `make-default No keeps override only and clears prompt`() =
        runTest {
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.chatModelAssignment.onModelOverrideSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()

            viewModel.chatModelAssignment.onDismissSwapDefault()
            runCurrent()

            assertTrue(setDefaultModel.calls.isEmpty())
            assertNull(viewModel.uiState.value.pendingSwapDefaultPrompt)
            assertNull(harness.chatInputCoordinator.pendingSwapDefault.value)
            assertEquals(
                ChatModelOverride.Provided(ProvidedModelConfigurationId("cloud-keep"), "Cloud Keep"),
                harness.chatInputCoordinator.selectedModelOverride.value,
            )
        }

    @Test
    fun `new chat clears staged swap prompt`() =
        runTest {
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.chatModelAssignment.onModelOverrideSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()
            assertTrue(viewModel.uiState.value.pendingSwapDefaultPrompt != null)

            viewModel.chatGenerationActions.createNewChat()
            runCurrent()

            assertNull(viewModel.uiState.value.pendingSwapDefaultPrompt)
            assertNull(harness.chatInputCoordinator.pendingSwapDefault.value)
            assertTrue(setDefaultModel.calls.isEmpty())
        }

    @Test
    fun `navigate to different chat clears staged swap prompt`() =
        runTest {
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.chatGenerationActions.onNavigationChatIdChanged(ChatId("chat-a"))
            runCurrent()
            viewModel.chatModelAssignment.onModelOverrideSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()
            assertTrue(viewModel.uiState.value.pendingSwapDefaultPrompt != null)

            viewModel.chatGenerationActions.onNavigationChatIdChanged(ChatId("chat-b"))
            runCurrent()

            assertNull(viewModel.uiState.value.pendingSwapDefaultPrompt)
            assertNull(harness.chatInputCoordinator.pendingSwapDefault.value)
            assertTrue(setDefaultModel.calls.isEmpty())
        }

    @Test
    fun `failed pick stages nothing`() =
        runTest {
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.chatModelAssignment.onModelOverrideSelected(AssignmentSelection.Tts("tts-1"))
            runCurrent()

            assertNull(viewModel.uiState.value.pendingSwapDefaultPrompt)
            assertNull(harness.chatInputCoordinator.pendingSwapDefault.value)
            assertNull(harness.chatInputCoordinator.selectedModelOverride.value)
            assertTrue(setDefaultModel.calls.isEmpty())
        }

    @Test
    fun `mode change away from OTHER clears staged swap prompt`() =
        runTest {
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.chatModelAssignment.onModelOverrideSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()
            assertTrue(viewModel.uiState.value.pendingSwapDefaultPrompt != null)

            viewModel.chatInputActions.onModeChange(ChatModeUi.DEFAULT)
            runCurrent()

            assertNull(viewModel.uiState.value.pendingSwapDefaultPrompt)
            assertNull(harness.chatInputCoordinator.pendingSwapDefault.value)
            assertTrue(setDefaultModel.calls.isEmpty())
        }
}
