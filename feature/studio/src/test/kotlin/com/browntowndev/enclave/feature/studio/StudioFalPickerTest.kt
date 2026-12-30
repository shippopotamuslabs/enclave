package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.application.usecase.media.GetStudioCapablePresetsUseCase
import com.browntowndev.enclave.application.usecase.media.ObserveEnabledMediaPickerModelsUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveAssignedMediaProviderUseCase
import com.browntowndev.enclave.core.testing.FakeByokFalMediaEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.feature.studio.coordinators.StudioModelOverrideCoordinator
import com.browntowndev.enclave.feature.studio.test.FakeStudioGenerationDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * ENC-1315 Studio slice: enabled preset-free Fal models (BYOK and Enclave
 * Cloud) list in the Studio Image/Video pickers, materialize a provider row
 * on select, and generate through the existing override path. The Provided
 * row carries a blank credential alias, which is the input the Fal adapters
 * branch on to route through the Enclave proxy instead of a vault key.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StudioFalPickerTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val vaultAlias = "vaulted:fal-cred-1"

    private val defaultModelRepository = FakeDefaultModelPort()
    private val mediaProviderRepository = FakeMediaProviderPort()
    private val localModelRepository = FakeLocalModelPort()
    private val fakeDispatcher = FakeStudioGenerationDispatcher()
    private lateinit var overrideCoordinator: StudioModelOverrideCoordinator
    private lateinit var viewModel: MultimodalViewModel

    private fun catalogUseCase(modelsByCredential: Map<String, List<DiscoveredApiModel>>) =
        ObserveEnabledMediaPickerModelsUseCase(
            apiModelCatalogPort =
                object : ApiModelCatalogPort {
                    override suspend fun fetchModels(
                        provider: ApiProvider,
                        credential: String,
                        baseUrl: String?,
                    ): ApiModelCatalogResult = ApiModelCatalogResult(modelsByCredential[credential].orEmpty())

                    override suspend fun fetchModel(
                        provider: ApiProvider,
                        credential: String,
                        modelId: String,
                        baseUrl: String?,
                    ): DiscoveredApiModel? = null

                    override suspend fun fetchFalCatalogPage(
                        credential: String,
                        category: String?,
                        query: String?,
                        status: String,
                    ): ApiModelCatalogResult = ApiModelCatalogResult(modelsByCredential[credential].orEmpty())
                },
            mediaProviderRepository = mediaProviderRepository,
            providedMediaEnabledModelsPort = FakeProvidedMediaEnabledModelsPort(),
            byokFalMediaEnabledModelsPort = FakeByokFalMediaEnabledModelsPort(),
            backoff = com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff(
                com.browntowndev.enclave.core.testing.TestClock(),
            ),
        )

    private fun imageModel(id: String) =
        DiscoveredApiModel(
            id = id,
            name = id,
            isImageGenerationCapable = true,
            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
        )

    private fun videoModel(id: String) =
        DiscoveredApiModel(
            id = id,
            name = id,
            isVideoGenerationCapable = true,
            tasks = setOf(MediaTask.TEXT_TO_VIDEO),
        )

    /** One BYOK preset row so the picker source discovers the vault alias. */
    private fun byokPresetRow() =
        MediaProviderAsset(
            id = MediaProviderId("cosmos-tti-preset"),
            displayName = "Cosmos 3 Super TTI",
            provider = ApiProvider.FAL,
            capability = MediaCapability.IMAGE,
            modelName = "nvidia/cosmos-3-super/text-to-image",
            credentialAlias = vaultAlias,
            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
        )

    private fun diffusionAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("sd-pack"),
                    displayName = "SD Pack",
                    huggingFaceModelName = "sd-pack",
                    remoteFileName = "sd.bin",
                    localFileName = "sd.bin",
                    sha256 = LocalImageGenerationModelRegistry.SD15_CPU_SHA256,
                    sizeInBytes = 1L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    source = DownloadSource.HUGGING_FACE,
                    utilityType = null,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId("sd-config"),
                        localModelId = LocalModelId("sd-pack"),
                        displayName = "SD Pack",
                        maxTokens = 0,
                        contextWindow = 0,
                        temperature = 0.0,
                        topP = 1.0,
                        topK = 1,
                        repetitionPenalty = 1.0,
                        systemPrompt = "",
                    ),
                ),
        )

    private fun createViewModel(catalog: Map<String, List<DiscoveredApiModel>>) {
        overrideCoordinator = StudioModelOverrideCoordinator()
        viewModel =
            MultimodalViewModelTestSupport.createViewModel(
                defaultModelRepository = defaultModelRepository,
                mediaProviderRepository = mediaProviderRepository,
                localModelRepository = localModelRepository,
                dispatcher = fakeDispatcher,
                overrideCoordinator = overrideCoordinator,
                getStudioCapablePresetsUseCase =
                    GetStudioCapablePresetsUseCase(localModelRepository, mediaProviderRepository),
                observeEnabledMediaPickerModelsUseCase = catalogUseCase(catalog),
            )
    }

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        kotlinx.coroutines.runBlocking {
            mediaProviderRepository.saveMediaProvider(byokPresetRow(), null)
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_GENERATION,
                    mediaProviderId = MediaProviderId("cosmos-tti-preset"),
                    displayName = "Cosmos 3 Super TTI",
                ),
            )
        }
        localModelRepository.setAssets(listOf(diffusionAsset()))
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `enabled BYOK Fal image model with no preset lists in Studio Image picker and is selectable`() =
        runTest {
            createViewModel(mapOf("" to emptyList(), vaultAlias to listOf(imageModel("fal-ai/flux/schnell"))))
            backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }
            advanceUntilIdle()

            viewModel.onOpenModelPicker()
            advanceUntilIdle()

            val options = viewModel.uiState.value.modelPickerAssets.mediaAssets
            val option = options.single { it.falModelId == "fal-ai/flux/schnell" }
            assertTrue(option.requiresMaterialization)
            assertEquals(vaultAlias, option.falCredentialAlias)

            viewModel.onStageModelSelection(option)
            advanceUntilIdle()
            viewModel.onConfirmModelSelection()
            advanceUntilIdle()

            val committed = overrideCoordinator.state.value.committedOverride
            assertTrue(committed is StudioModelOverride.MediaProvider)
            val providerId = (committed as StudioModelOverride.MediaProvider).providerId
            val saved = mediaProviderRepository.getMediaProvider(providerId)
            assertNotNull(saved)
            assertEquals(ApiProvider.FAL, saved!!.provider)
            assertEquals("fal-ai/flux/schnell", saved.modelName)
            assertEquals(vaultAlias, saved.credentialAlias)

            viewModel.onPromptChange("a sunset")
            viewModel.generate()
            advanceUntilIdle()
            assertEquals(committed, fakeDispatcher.lastStarted?.override)
        }

    @Test
    fun `enabled Enclave Cloud Fal image model lists and resolves to the proxy branch`() =
        runTest {
            createViewModel(
                mapOf("" to listOf(imageModel("fal-ai/flux/dev")), vaultAlias to emptyList()),
            )
            backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }
            advanceUntilIdle()

            viewModel.onOpenModelPicker()
            advanceUntilIdle()

            val options = viewModel.uiState.value.modelPickerAssets.mediaAssets
            val option = options.single { it.falModelId == "fal-ai/flux/dev" }
            assertEquals("", option.falCredentialAlias)
            assertTrue(option.requiresMaterialization)

            viewModel.onStageModelSelection(option)
            advanceUntilIdle()
            viewModel.onConfirmModelSelection()
            advanceUntilIdle()

            val committed = overrideCoordinator.state.value.committedOverride as StudioModelOverride.MediaProvider
            // The existing generation boundary: ResolveAssignedMediaProviderUseCase
            // turns the override into the provider asset the Fal adapters consume.
            // A blank alias yields no vault credential id, so the adapters take
            // the Provided (proxy) branch and never call Fal with a provided key.
            val resolved =
                ResolveAssignedMediaProviderUseCase(defaultModelRepository, mediaProviderRepository)(
                    ModelType.IMAGE_GENERATION,
                    committed,
                ).getOrThrow()
            assertEquals("fal-ai/flux/dev", resolved.modelName)
            assertEquals("", resolved.credentialAlias)
            assertNull(ByokVaultCredentialMarker.vaultCredentialIdFromAlias(resolved.credentialAlias))

            viewModel.onPromptChange("a sunset")
            viewModel.generate()
            advanceUntilIdle()
            assertEquals(committed, fakeDispatcher.lastStarted?.override)
        }

    @Test
    fun `local model lists in Image picker and enabled Fal video model lists in Video picker`() =
        runTest {
            createViewModel(
                mapOf(
                    "" to listOf(videoModel("fal-ai/grok-video")),
                    vaultAlias to emptyList(),
                ),
            )
            backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }
            advanceUntilIdle()

            viewModel.onOpenModelPicker()
            advanceUntilIdle()
            val imageAssets = viewModel.uiState.value.modelPickerAssets
            assertTrue(imageAssets.localAssets.any { it.displayName == "SD Pack" }, imageAssets.localAssets.toString())

            viewModel.onMediaTypeChange(MediaCapability.VIDEO.toUi())
            advanceUntilIdle()
            viewModel.onOpenModelPicker()
            advanceUntilIdle()
            val videoAssets = viewModel.uiState.value.modelPickerAssets
            assertTrue(
                videoAssets.mediaAssets.any { it.falModelId == "fal-ai/grok-video" },
                videoAssets.mediaAssets.toString(),
            )
        }
}
