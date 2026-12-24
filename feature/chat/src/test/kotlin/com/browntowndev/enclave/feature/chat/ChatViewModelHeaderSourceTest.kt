package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.application.usecase.chat.ChatCapablePresets
import com.browntowndev.enclave.application.usecase.chat.GetModelDisplayNameUseCase
import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-593: the header source badge (`selectedModeSource`) follows the same
 * model the header name shows — DEFAULT slot source for FAST/THINKING,
 * override kind for OTHER, nothing for council/no-model/decrypt-failed.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelHeaderSourceTest {
    private val settingsUseCases = FakeChatSettingsUseCases()
    private val chatUseCases = FakeChatUseCases()
    private val displayNames = FakeGetModelDisplayNameUseCase()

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
    }

    private fun createViewModel(result: ModelDisplayNameResult): ChatViewModel {
        displayNames.result = result
        return createViewModelWith(displayNames, FakeActiveModelProvider())
    }

    private fun createViewModelWith(
        modelDisplayNamesUseCase: GetModelDisplayNameUseCase,
        activeModelProvider: FakeActiveModelProvider,
    ): ChatViewModel =
        ChatViewModelTestSupport.createHarness(
            settingsUseCases = settingsUseCases,
            chatUseCases = chatUseCases,
            savedStateHandle = SavedStateHandle(),
            cancelInferenceUseCase = FakeCancelInferenceUseCase(),
            inferenceLockManager = FakeInferenceLockManager(),
            modelDisplayNamesUseCase = modelDisplayNamesUseCase,
            activeModelProvider = activeModelProvider,
            toolExecutionEventPort = FakeToolExecutionEventPort(),
            errorHandler = FakeViewModelErrorHandler(),
            loggingPort = FakeLoggingPort(),
            activeChatTurnSnapshotPort = FakeActiveChatTurnSnapshotPort(),
            playbackController = FakeTtsPlaybackController(),
            studioRepository = FakeStudioPort(),
            shareChatUseCase = FakeShareChatUseCase(),
            chatRepository = FakeChatPort(),
            exportArtifactDocumentsUseCase = FakeExportArtifactDocumentsUseCase(),
            stageImageAttachmentUseCase = FakeStageImageAttachmentUseCase(),
        ).viewModel

    @Test
    fun `fast mode derives ENCLAVE_CLOUD badge from real use case over provided configuration`() =
        runTest {
            val provider =
                FakeActiveModelProvider(
                    configuration =
                        ActiveModelConfiguration(
                            id = LocalModelConfigurationId("cfg-provided"),
                            isLocal = false,
                            name = "Cloud Model",
                            modelId = "cloud-1",
                            systemPrompt = null,
                            temperature = null,
                            topK = null,
                            topP = null,
                            maxTokens = null,
                            minP = null,
                            repetitionPenalty = null,
                            contextWindow = null,
                            thinkingEnabled = false,
                            isProvided = true,
                        ),
                )
            val viewModel = createViewModelWith(GetModelDisplayNameUseCase(provider), provider)
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModeChange(ChatModeUi.FAST)
            runCurrent()

            assertEquals("Cloud Model", viewModel.uiState.value.selectedModeModelName)
            assertEquals(ChatModelSourceUi.ENCLAVE_CLOUD, viewModel.uiState.value.selectedModeSource)
        }

    @Test
    fun `fast mode with local default shows LOCAL badge`() =
        runTest {
            val viewModel =
                createViewModel(ModelDisplayNameResult.Resolved("Gemma 4 E4B", ModelSource.ON_DEVICE))
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModeChange(ChatModeUi.FAST)
            runCurrent()

            assertEquals("Gemma 4 E4B", viewModel.uiState.value.selectedModeModelName)
            assertEquals(ChatModelSourceUi.LOCAL, viewModel.uiState.value.selectedModeSource)
        }

    @Test
    fun `fast mode with byok default shows BYOK badge`() =
        runTest {
            val viewModel =
                createViewModel(ModelDisplayNameResult.Resolved("GPT-4o", ModelSource.API))
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModeChange(ChatModeUi.FAST)
            runCurrent()

            assertEquals("GPT-4o", viewModel.uiState.value.selectedModeModelName)
            assertEquals(ChatModelSourceUi.BYOK, viewModel.uiState.value.selectedModeSource)
        }

    @Test
    fun `fast mode with enclave cloud default shows ENCLAVE_CLOUD badge`() =
        runTest {
            val viewModel =
                createViewModel(ModelDisplayNameResult.Resolved("Cloud Keep", ModelSource.PROVIDED))
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModeChange(ChatModeUi.FAST)
            runCurrent()

            assertEquals("Cloud Keep", viewModel.uiState.value.selectedModeModelName)
            assertEquals(ChatModelSourceUi.ENCLAVE_CLOUD, viewModel.uiState.value.selectedModeSource)
        }

    @Test
    fun `thinking mode mirrors the default slot badge`() =
        runTest {
            val viewModel =
                createViewModel(ModelDisplayNameResult.Resolved("GPT-4o", ModelSource.API))
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModeChange(ChatModeUi.THINKING)
            runCurrent()

            assertEquals("GPT-4o", viewModel.uiState.value.selectedModeModelName)
            assertEquals(ChatModelSourceUi.BYOK, viewModel.uiState.value.selectedModeSource)
        }

    @Test
    fun `other mode with local pick shows LOCAL badge`() =
        runTest {
            val viewModel =
                createViewModel(ModelDisplayNameResult.Resolved("Gemma 4 E4B", ModelSource.ON_DEVICE))
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModelOverrideSelected(AssignmentSelection.Local("local-config-1"))
            runCurrent()

            assertEquals(ChatModeUi.OTHER, viewModel.uiState.value.selectedMode)
            assertEquals("Local Pick", viewModel.uiState.value.selectedModeModelName)
            assertEquals(ChatModelSourceUi.LOCAL, viewModel.uiState.value.selectedModeSource)
        }

    @Test
    fun `other mode with api pick shows BYOK badge`() =
        runTest {
            val viewModel =
                createViewModel(ModelDisplayNameResult.Resolved("Gemma 4 E4B", ModelSource.ON_DEVICE))
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModelOverrideSelected(AssignmentSelection.Api("api-config-1"))
            runCurrent()

            assertEquals(ChatModeUi.OTHER, viewModel.uiState.value.selectedMode)
            assertEquals("API Pick", viewModel.uiState.value.selectedModeModelName)
            assertEquals(ChatModelSourceUi.BYOK, viewModel.uiState.value.selectedModeSource)
        }

    @Test
    fun `other mode with provided pick shows ENCLAVE_CLOUD badge`() =
        runTest {
            val viewModel =
                createViewModel(ModelDisplayNameResult.Resolved("Gemma 4 E4B", ModelSource.ON_DEVICE))
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModelOverrideSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()

            assertEquals(ChatModeUi.OTHER, viewModel.uiState.value.selectedMode)
            assertEquals("Cloud Keep", viewModel.uiState.value.selectedModeModelName)
            assertEquals(ChatModelSourceUi.ENCLAVE_CLOUD, viewModel.uiState.value.selectedModeSource)
        }

    @Test
    fun `council mode shows no name and no badge`() =
        runTest {
            val viewModel =
                createViewModel(ModelDisplayNameResult.Resolved("GPT-4o", ModelSource.API))
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModeChange(ChatModeUi.COUNCIL)
            runCurrent()

            assertNull(viewModel.uiState.value.selectedModeModelName)
            assertNull(viewModel.uiState.value.selectedModeSource)
        }

    @Test
    fun `no configured model shows no badge`() =
        runTest {
            val viewModel = createViewModel(ModelDisplayNameResult.Resolved(""))
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModeChange(ChatModeUi.FAST)
            runCurrent()

            assertNull(viewModel.uiState.value.selectedModeModelName)
            assertNull(viewModel.uiState.value.selectedModeSource)
        }

    @Test
    fun `decrypt failed shows vault copy and no badge`() =
        runTest {
            val viewModel = createViewModel(ModelDisplayNameResult.DecryptFailed)
            collectChatUiState(viewModel)
            advanceUntilIdle()
            viewModel.onModeChange(ChatModeUi.FAST)
            runCurrent()

            assertEquals(
                ChatInferenceErrorCopyMapper.MODEL_SETTINGS_DECRYPT_MESSAGE,
                viewModel.uiState.value.selectedModeModelName,
            )
            assertNull(viewModel.uiState.value.selectedModeSource)
        }
}
