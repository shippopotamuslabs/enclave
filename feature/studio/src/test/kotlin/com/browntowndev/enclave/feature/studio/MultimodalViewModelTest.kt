package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.core.testing.FakeLoggingPort

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.repository.StudioAlbumAsset
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.usecase.media.GetImageGenerationCapabilitiesUseCase
import com.browntowndev.enclave.application.usecase.media.GetStudioCapablePresetsUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveMediaModelTypeUseCase
import com.browntowndev.enclave.application.usecase.media.StudioTtsPlaybackUseCase
import com.browntowndev.enclave.application.usecase.studio.AddEphemeralMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.CreateStudioAlbumUseCase
import com.browntowndev.enclave.application.usecase.studio.DeleteStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.GetStudioMediaByIdUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveEphemeralStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveStudioAlbumsUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.PromoteEphemeralMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.RemoveEphemeralMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.StudioGenerationSession
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeShareMediaPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeUiSelectionRepository
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.feature.studio.coordinators.StudioAlbumSelectionCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioCapabilitiesCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioGenerationCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioMediaActionsCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioModelOverrideCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPlaybackCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPromptCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioRemoteCapabilitiesCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioResolvedModelCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioSpeechCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioUiStateReducer
import com.browntowndev.enclave.feature.studio.test.FakeStudioGenerationDispatcher
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MultimodalViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val shareMediaPort = FakeShareMediaPort()
    private val studioRepository = FakeStudioPort()
    private val defaultModelRepository = FakeDefaultModelPort()
    private val mediaProviderRepository = FakeMediaProviderPort()
    private val resolveMediaProviderCapabilitiesUseCase =
        FakeResolveMediaProviderCapabilitiesUseCase(
            ProviderCapabilities(
                supportedAspectRatios = AspectRatio.entries.toList(),
                supportedImageQualities = listOf(GenerationQuality.SPEED),
                supportedVideoQualities = listOf(GenerationQuality.SPEED),
                supportedVideoResolutions = listOf("480p"),
                supportedVideoDurations = listOf(5),
                supportsVideo = true,
            ),
        )
    private val localModelRepository = FakeLocalModelPort()
    private val getImageGenerationCapabilitiesUseCase =
        GetImageGenerationCapabilitiesUseCase(localModelRepository)
    private val listenToSpeechUseCase = FakeListenToSpeechUseCase()
    private val chatUseCases = FakeChatUseCases(listenToSpeechUseCase)
    private val playbackController = FakeTtsPlaybackController()
    private val dispatcher = FakeStudioGenerationDispatcher()
    private val errorHandler = FakeViewModelErrorHandler()
    private lateinit var generationCoordinator: StudioGenerationCoordinator
    private lateinit var albumSelectionCoordinator: StudioAlbumSelectionCoordinator
    private lateinit var speechCoordinator: StudioSpeechCoordinator
    private lateinit var playbackCoordinator: StudioPlaybackCoordinator
    private lateinit var studioUiStateReducer: StudioUiStateReducer
    private lateinit var promptCoordinator: StudioPromptCoordinator

    private val allMediaFlow get() = studioRepository.mediaState
    private val ephemeralMediaFlow get() = studioRepository.ephemeralState
    private val allAlbumsFlow get() = studioRepository.albumsState
    private val generationErrorFlow get() = studioRepository.generationErrorState
    private val generationProgressFlow get() = studioRepository.generationProgressState
    private val activeGenerationFlow get() = studioRepository.activeGenerationState
    private val speechEvents get() = listenToSpeechUseCase.events

    // ENC-27/28: recorded invocations on the fakes replace MockK verify; tests
    // assert this recorded state instead of interaction verification.
    private val startGenerationPrompts: List<String>
        get() = dispatcher.startedCalls.map { it.prompt }
    private val shareMediaCalls get() = shareMediaPort.shareMediaCalls
    private val getMediaByIdCalls get() = studioRepository.getMediaByIdCalls
    private val promoteEphemeralMediaCalls get() = studioRepository.promoteEphemeralMediaCalls
    private val addEphemeralMediaCalls get() = studioRepository.addEphemeralMediaCalls
    private val setStudioMediaTypeCalls get() = uiSelectionRepository.setStudioMediaTypeCalls
    private val listenToSpeechCallCount get() = listenToSpeechUseCase.callCount
    private val uiSelectionRepository = FakeUiSelectionRepository()

    private lateinit var viewModel: MultimodalViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        val mediaProviderId = MediaProviderId("test-provider")
        val assignment =
            DefaultModelAssignment(
                modelType = ModelType.IMAGE_GENERATION,
                mediaProviderId = mediaProviderId,
            )
        val videoAssignment =
            DefaultModelAssignment(
                modelType = ModelType.VIDEO_GENERATION,
                mediaProviderId = mediaProviderId,
            )
        val providerAsset =
            MediaProviderAsset(
                id = mediaProviderId,
                displayName = "Test Provider",
                provider = ApiProvider.OPENAI,
                capability = MediaCapability.IMAGE,
                credentialAlias = "test-alias",
            )

        val musicAssignment =
            DefaultModelAssignment(
                modelType = ModelType.MUSIC_GENERATION,
                mediaProviderId = mediaProviderId,
            )
        val imageToVideoAssignment =
            DefaultModelAssignment(
                modelType = ModelType.IMAGE_TO_VIDEO,
                mediaProviderId = mediaProviderId,
            )

        defaultModelRepository.seed(assignment)
        defaultModelRepository.seed(videoAssignment)
        defaultModelRepository.seed(musicAssignment)
        defaultModelRepository.seed(imageToVideoAssignment)
        kotlinx.coroutines.runBlocking { mediaProviderRepository.saveMediaProvider(providerAsset, null) }

        studioRepository.saveMediaOverride =
            StudioMediaAsset(
                id = "perm-1",
                localUri = "files://permanent.jpg",
                prompt = "test",
                mediaType = "IMAGE",
                createdAt = 1L,
                albumId = "album-123",
            )
        studioRepository.cacheEphemeralUri = "cache://video.mp4"

        localModelRepository.seedAssetForConfig(
            LocalModelConfigurationId("sd15-local-config"),
            ModelPackTestFixtures.diffusionAsset(),
        )
        localModelRepository.seedAssetForConfig(
            LocalModelConfigurationId("sdxl-local-config"),
            ModelPackTestFixtures.sdxlDiffusionAsset(),
        )
        localModelRepository.seedAssetForConfig(
            LocalModelConfigurationId(ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID),
            ModelPackTestFixtures.juggernautDiffusionAsset(),
        )

        generationCoordinator = StudioGenerationCoordinator(StudioGenerationSession(studioRepository, dispatcher), errorHandler)
        albumSelectionCoordinator =
            StudioAlbumSelectionCoordinator(
                ObserveEphemeralStudioMediaUseCase(studioRepository),
                ObserveStudioAlbumsUseCase(studioRepository),
                ObserveStudioMediaUseCase(studioRepository),
                CreateStudioAlbumUseCase(studioRepository),
                PromoteEphemeralMediaUseCase(studioRepository),
            )
        speechCoordinator = StudioSpeechCoordinator(chatUseCases, errorHandler)
        playbackCoordinator = StudioPlaybackCoordinator(StudioTtsPlaybackUseCase(playbackController))
        studioUiStateReducer = StudioUiStateReducer()
        viewModel = createViewModel()
    }

    private fun createViewModel(): MultimodalViewModel {
        val capabilitiesCoordinator = StudioCapabilitiesCoordinator()
        val remoteCapabilitiesCoordinator =
            StudioRemoteCapabilitiesCoordinator(resolveMediaProviderCapabilitiesUseCase)
        promptCoordinator =
            StudioPromptCoordinator(generationCoordinator)
        val mediaActionsCoordinator =
            StudioMediaActionsCoordinator(
                ShareStudioMediaUseCase(shareMediaPort),
                GetStudioMediaByIdUseCase(studioRepository),
                AddEphemeralMediaUseCase(studioRepository),
                DeleteStudioMediaUseCase(studioRepository),
                RemoveEphemeralMediaUseCase(studioRepository),
                generationCoordinator,
            )
        return MultimodalViewModel(
            observeDefaultModelAssignments =
                com.browntowndev.enclave.application.usecase.studio.ObserveDefaultModelAssignmentsUseCase(
                    defaultModelRepository,
                ),
            getMediaProviders =
                com.browntowndev.enclave.application.usecase.studio
                    .GetMediaProvidersUseCase(mediaProviderRepository),
            getImageGenerationCapabilitiesUseCase = getImageGenerationCapabilitiesUseCase,
            generationCoordinator = generationCoordinator,
            albumSelectionCoordinator = albumSelectionCoordinator,
            speechCoordinator = speechCoordinator,
            playbackCoordinator = playbackCoordinator,
            studioUiStateReducer = studioUiStateReducer,
            capabilitiesCoordinator = capabilitiesCoordinator,
            remoteCapabilitiesCoordinator = remoteCapabilitiesCoordinator,
            promptCoordinator = promptCoordinator,
            mediaActionsCoordinator = mediaActionsCoordinator,
            getSelectedStudioMediaType =
                com.browntowndev.enclave.application.usecase.studio.GetSelectedStudioMediaTypeUseCase(
                    uiSelectionRepository,
                ),
            setSelectedStudioMediaType =
                com.browntowndev.enclave.application.usecase.studio.SetSelectedStudioMediaTypeUseCase(
                    uiSelectionRepository,
                ),
            overrideCoordinator = StudioModelOverrideCoordinator(),
            resolvedModelCoordinator =
                StudioResolvedModelCoordinator(
                    resolveMediaModelTypeUseCase = ResolveMediaModelTypeUseCase(),
                    getMediaProvidersUseCase =
                        com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase(
                            mediaProviderRepository,
                        ),
                ),
            getStudioCapablePresetsUseCase =
                com.browntowndev.enclave.application.usecase.media.GetStudioCapablePresetsUseCase(
                    localModelRepository,
                    mediaProviderRepository,
                ),
            optionalPackUseCases =
                com.browntowndev.enclave.core.testing.download
                    .FakeInFeatureOptionalPackUseCases()
                    .bundle,
            errorHandler = errorHandler,
            loggingPort = FakeLoggingPort(),
        )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `ST1 generation completes with media visible and isGenerating false`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            viewModel.onPromptChange("sunset mountains")
            viewModel.generate()
            assertTrue(viewModel.uiState.value.isGenerating)

            ephemeralMediaFlow.value =
                listOf(
                    StudioMediaAsset(
                        id = "gen-1",
                        localUri = "cache://generated.jpg",
                        prompt = "sunset mountains",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                    ),
                )
            activeGenerationFlow.value = null
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isGenerating)
            assertEquals(1, state.gallery.size)
            assertEquals("gen-1", state.gallery.first().id)
            assertEquals("cache://generated.jpg", state.gallery.first().localUri)

            job.cancel()
        }

    @Test
    fun `generate dispatches prompt without a local moderation check`() =
        runTest {
            viewModel =
                MultimodalViewModel(
                    observeDefaultModelAssignments =
                        com.browntowndev.enclave.application.usecase.studio
                            .ObserveDefaultModelAssignmentsUseCase(
                                defaultModelRepository,
                            ),
                    getMediaProviders =
                        com.browntowndev.enclave.application.usecase.studio.GetMediaProvidersUseCase(
                            mediaProviderRepository,
                        ),
                    getImageGenerationCapabilitiesUseCase = getImageGenerationCapabilitiesUseCase,
                    generationCoordinator = generationCoordinator,
                    albumSelectionCoordinator = albumSelectionCoordinator,
                    speechCoordinator = speechCoordinator,
                    playbackCoordinator = playbackCoordinator,
                    studioUiStateReducer = studioUiStateReducer,
                    capabilitiesCoordinator = StudioCapabilitiesCoordinator(),
                    remoteCapabilitiesCoordinator = StudioRemoteCapabilitiesCoordinator(resolveMediaProviderCapabilitiesUseCase),
                    promptCoordinator =
                        StudioPromptCoordinator(generationCoordinator),
                    mediaActionsCoordinator =
                        StudioMediaActionsCoordinator(
                            ShareStudioMediaUseCase(shareMediaPort),
                            GetStudioMediaByIdUseCase(studioRepository),
                            AddEphemeralMediaUseCase(studioRepository),
                            DeleteStudioMediaUseCase(studioRepository),
                            RemoveEphemeralMediaUseCase(studioRepository),
                            generationCoordinator,
                        ),
                    getSelectedStudioMediaType =
                        com.browntowndev.enclave.application.usecase.studio.GetSelectedStudioMediaTypeUseCase(
                            uiSelectionRepository,
                        ),
                    setSelectedStudioMediaType =
                        com.browntowndev.enclave.application.usecase.studio.SetSelectedStudioMediaTypeUseCase(
                            uiSelectionRepository,
                        ),
                    overrideCoordinator = StudioModelOverrideCoordinator(),
                    resolvedModelCoordinator =
                        StudioResolvedModelCoordinator(
                            resolveMediaModelTypeUseCase = ResolveMediaModelTypeUseCase(),
                            getMediaProvidersUseCase =
                                com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase(
                                    mediaProviderRepository,
                                ),
                        ),
                    getStudioCapablePresetsUseCase =
                        com.browntowndev.enclave.application.usecase.media.GetStudioCapablePresetsUseCase(
                            localModelRepository,
                            mediaProviderRepository,
                        ),
                    optionalPackUseCases =
                        com.browntowndev.enclave.core.testing.download
                            .FakeInFeatureOptionalPackUseCases()
                            .bundle,
                    errorHandler = errorHandler,
                    loggingPort = FakeLoggingPort(),
                )

            viewModel.onPromptChange("blocked studio prompt but trusted")
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            viewModel.generate()
            advanceUntilIdle()

            // No local moderation gate runs before dispatch, so the prompt reaches generation.
            assertEquals(1, startGenerationPrompts.size)
            job.cancel()
        }

    @Test
    fun `uiState emits typed studio state without generation error`() =
        runTest {
            viewModel.uiState.test {
                val initial = awaitItem()
                assertEquals("", initial.prompt)
                assertFalse(initial.isGenerating)

                viewModel.onPromptChange("studio prompt")
                val updated = awaitItem()
                assertEquals("studio prompt", updated.prompt)

                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `capabilities should be updated via use case`() =
        runTest {
            val capabilities =
                ProviderCapabilities(
                    supportedAspectRatios = listOf(AspectRatio.ONE_ONE, AspectRatio.SIXTEEN_NINE),
                    supportedImageQualities = listOf(GenerationQuality.SPEED, GenerationQuality.HD),
                    supportedVideoQualities = emptyList(),
                    supportedVideoResolutions = emptyList(),
                    supportedVideoDurations = emptyList(),
                    supportsVideo = false,
                )
            resolveMediaProviderCapabilitiesUseCase.result = capabilities

            viewModel = createViewModel()
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(
                listOf(AspectRatio.ONE_ONE.toUi(), AspectRatio.SIXTEEN_NINE.toUi()),
                state.capabilities?.supportedAspectRatios,
            )
            assertEquals(
                listOf(GenerationQuality.SPEED.toUi(), GenerationQuality.HD.toUi()),
                state.capabilities?.supportedImageQualities,
            )
            job.cancel()
        }

    @Test
    fun `local image generation assignment surfaces on-device capabilities`() =
        runTest {
            val localConfigId =
                com.browntowndev.enclave.domain.model.config
                    .LocalModelConfigurationId("sd15-local-config")
            val localImageAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_GENERATION,
                    localConfigId = localConfigId,
                )
            defaultModelRepository.emitDefaults(listOf(localImageAssignment))
            mediaProviderRepository.emitProviders(emptyList())

            viewModel = createViewModel()
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(listOf(AspectRatio.ONE_ONE.toUi()), state.capabilities?.supportedAspectRatios)
            assertEquals(listOf("512x512"), state.capabilities?.supportedImageResolutions)
            assertFalse(state.isCapabilitiesLoading)
            job.cancel()
        }

    @Test
    fun `switching media type while fal schema fetch is in flight keeps loading active`() =
        runTest {
            val mediaProviderId = MediaProviderId("fal-provider")
            val falProvider =
                MediaProviderAsset(
                    id = mediaProviderId,
                    displayName = "Fal",
                    provider = ApiProvider.FAL,
                    capability = MediaCapability.IMAGE,
                    credentialAlias = "fal-alias",
                    modelName = "fal-ai/flux/dev",
                )
            val imageAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_GENERATION,
                    mediaProviderId = mediaProviderId,
                )
            val videoAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.VIDEO_GENERATION,
                    mediaProviderId = mediaProviderId,
                )
            val imageEditAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_EDIT,
                    mediaProviderId = mediaProviderId,
                )
            val imageToVideoAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_TO_VIDEO,
                    mediaProviderId = mediaProviderId,
                )
            defaultModelRepository.emitDefaults(listOf(imageAssignment, videoAssignment, imageEditAssignment, imageToVideoAssignment))
            mediaProviderRepository.emitProviders(listOf(falProvider))

            val remoteFetchGate = CompletableDeferred<Unit>()
            val resolvedCapabilities =
                ProviderCapabilities(
                    supportedAspectRatios = listOf(AspectRatio.ONE_ONE),
                    supportedImageQualities = listOf(GenerationQuality.SPEED),
                    supportedVideoQualities = listOf(GenerationQuality.SPEED),
                    supportedVideoResolutions = listOf("480p"),
                    supportedVideoDurations = listOf(5),
                    supportsVideo = true,
                )
            resolveMediaProviderCapabilitiesUseCase.result = resolvedCapabilities
            resolveMediaProviderCapabilitiesUseCase.gate = remoteFetchGate

            viewModel = createViewModel()
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.isCapabilitiesLoading)

            viewModel.onMediaTypeChange(MediaCapability.VIDEO.toUi())
            assertTrue(
                viewModel.uiState.value.isCapabilitiesLoading,
                "Loading must stay active until the superseding fetch completes",
            )

            remoteFetchGate.complete(Unit)
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isCapabilitiesLoading)
            assertEquals(resolvedCapabilities.toUi(), viewModel.uiState.value.capabilities)
            job.cancel()
        }

    @Test
    fun `generate exposes moderation failure message for snackbar`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            viewModel.onPromptChange("rejected prompt")
            viewModel.generate()

            generationErrorFlow.value = "Prompt rejected due to moderation."
            advanceUntilIdle()

            assertEquals("Prompt rejected due to moderation.", viewModel.uiState.value.error)
            job.cancel()
        }

    @Test
    fun `generate exposes fal content policy failure as moderation event`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            viewModel.onPromptChange("mock microsoft")
            viewModel.generate()
            advanceUntilIdle()

            viewModel.moderationEvents.test {
                generationErrorFlow.value =
                    "fal video generation failed: could not fetch queue result from " +
                    "https://queue.fal.run/bytedance/seedance-2.0/requests/test " +
                    "(fal queue result failed: 422 Output video has sensitive content.)"
                advanceUntilIdle()

                val event = awaitItem()
                assertTrue(event is ModerationEvent.Blocked)
                cancelAndIgnoreRemainingEvents()
            }

            assertNull(viewModel.uiState.value.error)
            job.cancel()
        }

    @Test
    fun `generate clears visible prompt while preserving submitted prompt for generation`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            viewModel.onPromptChange("studio prompt")
            viewModel.generate()
            assertEquals("", viewModel.uiState.value.prompt)

            advanceUntilIdle()
            assertEquals(1, startGenerationPrompts.size)
            job.cancel()
        }

    @Test
    fun `scroll threshold only generates after prompt is sent and resets generating state`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            viewModel.onPromptChange("scroll prompt")
            viewModel.onContinualModeToggle(true)

            // Before generate, threshold hit is ignored
            viewModel.onGenerativeScrollThresholdVisible(anchorAssetId = "anchor-0")
            assertEquals(0, startGenerationPrompts.size)

            // Initial generate
            viewModel.generate()
            assertEquals(1, startGenerationPrompts.size)
            assertTrue(viewModel.uiState.value.isGenerating)

            // Simulate generation completion to reset active generation tracking
            ephemeralMediaFlow.value =
                listOf(StudioMediaAsset(id = "1", localUri = "uri", prompt = "p", mediaType = "IMAGE", createdAt = 1L))
            activeGenerationFlow.value = null
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isGenerating)

            // First threshold hit
            viewModel.onGenerativeScrollThresholdVisible(anchorAssetId = "anchor-1")
            assertEquals(2, startGenerationPrompts.size)
            assertTrue(viewModel.uiState.value.isGenerating)

            // Simulate second completion
            ephemeralMediaFlow.value =
                ephemeralMediaFlow.value + StudioMediaAsset(id = "2", localUri = "uri2", prompt = "p", mediaType = "IMAGE", createdAt = 2L)
            activeGenerationFlow.value = null
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isGenerating)

            // Second threshold hit with same anchor should be ignored (internal consumedScrollAnchors)
            viewModel.onGenerativeScrollThresholdVisible(anchorAssetId = "anchor-1")
            assertEquals(2, startGenerationPrompts.size)

            // Third threshold hit with new anchor should work
            viewModel.onGenerativeScrollThresholdVisible(anchorAssetId = "anchor-2")
            assertEquals(3, startGenerationPrompts.size)

            job.cancel()
        }

    @Test
    fun `prompt change disarms active continual generation`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            viewModel.onPromptChange("first prompt")
            viewModel.onContinualModeToggle(true)
            viewModel.generate()
            assertTrue(viewModel.uiState.value.isContinualGenerationActive)

            // Simulate completion so next hit is possible
            ephemeralMediaFlow.value =
                listOf(StudioMediaAsset(id = "1", localUri = "uri", prompt = "p", mediaType = "IMAGE", createdAt = 1L))
            advanceUntilIdle()

            viewModel.onPromptChange("second prompt")
            viewModel.onGenerativeScrollThresholdVisible(anchorAssetId = "anchor-1")

            assertFalse(viewModel.uiState.value.isContinualGenerationActive)
            assertEquals(1, startGenerationPrompts.size)
            job.cancel()
        }

    @Test
    fun `onSaveSelectedMediaToAlbum moves selected media and clears selection`() =
        runTest {
            val assetId = "asset-1"
            studioRepository.promoteOverride =
                StudioMediaAsset(
                    id = "perm-1",
                    localUri = "files://permanent.jpg",
                    prompt = "test",
                    mediaType = "IMAGE",
                    createdAt = 1L,
                    albumId = "album-123",
                )

            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            ephemeralMediaFlow.value =
                listOf(
                    StudioMediaAsset(
                        id = assetId,
                        localUri = "cache://ephemeral.jpg",
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                    ),
                )
            advanceUntilIdle()

            viewModel.toggleMediaSelection(assetId)
            viewModel.onToggleSaveBottomSheet()

            viewModel.onSaveSelectedMediaToAlbum("album-123")

            ephemeralMediaFlow.value = emptyList()
            allAlbumsFlow.value = listOf(StudioAlbumAsset(id = "album-123", name = "Test Album"))
            allMediaFlow.value =
                listOf(
                    StudioMediaAsset(
                        id = "perm-1",
                        localUri = "files://permanent.jpg",
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                        albumId = "album-123",
                    ),
                )
            advanceUntilIdle()

            assertTrue(
                viewModel.uiState.value.selectedMediaItemIds
                    .isEmpty(),
            )
            assertFalse(viewModel.uiState.value.isSaveBottomSheetOpen)
            assertEquals(1, viewModel.uiState.value.gallery.size)
            assertEquals(
                "album-123",
                viewModel.uiState.value.gallery
                    .first()
                    .albumId,
            )

            assertEquals(listOf(assetId to "album-123"), promoteEphemeralMediaCalls)

            job.cancel()
        }

    @Test
    fun `onAnimateMedia with autoAnimate true starts service`() =
        runTest {
            val assetId = "test-id"
            val asset = StudioMediaAsset(id = assetId, prompt = "original prompt", localUri = "uri", mediaType = "IMAGE", createdAt = 0L)
            studioRepository.emitMedia(listOf(asset))

            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            viewModel.onAnimateMedia(
                assetId = assetId,
                autoAnimate = true,
                customPrompt = "custom prompt",
            )
            advanceUntilIdle()

            assertEquals(1, startGenerationPrompts.size)
            job.cancel()
        }

    @Test
    fun `shareMedia passes correct URIs to ShareMediaPort`() =
        runTest {
            val assetId = "asset-1"
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            ephemeralMediaFlow.value =
                listOf(
                    StudioMediaAsset(
                        id = assetId,
                        localUri = "cache://ephemeral.jpg",
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                    ),
                )
            advanceUntilIdle()

            viewModel.shareMedia(setOf(assetId))
            advanceUntilIdle()
            assertEquals(listOf(listOf("cache://ephemeral.jpg") to "*/*"), shareMediaCalls)
            job.cancel()
        }

    @Test
    fun `shareSingleMedia resolves persisted album media`() =
        runTest {
            val assetId = "perm-1"
            val persistedUri = "file:///data/user/0/com.app/files/permanent.jpg"
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = assetId,
                        localUri = persistedUri,
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                        albumId = "album-123",
                    ),
                ),
            )

            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            ephemeralMediaFlow.value = emptyList()
            advanceUntilIdle()

            viewModel.shareSingleMedia(assetId)
            advanceUntilIdle()

            assertEquals(listOf(listOf(persistedUri) to "image/*"), shareMediaCalls)
            job.cancel()
        }

    @Test
    fun `shareMedia resolves persisted album media`() =
        runTest {
            val assetId = "perm-1"
            val persistedUri = "file:///data/user/0/com.app/files/permanent.jpg"
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = assetId,
                        localUri = persistedUri,
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                        albumId = "album-123",
                    ),
                ),
            )

            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            ephemeralMediaFlow.value = emptyList()
            advanceUntilIdle()

            viewModel.shareMedia(setOf(assetId))
            advanceUntilIdle()

            assertEquals(listOf(listOf(persistedUri) to "*/*"), shareMediaCalls)
            job.cancel()
        }

    @Test
    fun `shareMedia resolves mix of ephemeral and persisted media`() =
        runTest {
            val ephemeralId = "asset-1"
            val ephemeralUri = "cache://ephemeral.jpg"
            val persistedId = "perm-1"
            val persistedUri = "file:///data/user/0/com.app/files/permanent.jpg"

            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = persistedId,
                        localUri = persistedUri,
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 2L,
                        albumId = "album-123",
                    ),
                ),
            )

            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            ephemeralMediaFlow.value =
                listOf(
                    StudioMediaAsset(
                        id = ephemeralId,
                        localUri = ephemeralUri,
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                    ),
                )
            advanceUntilIdle()

            viewModel.shareMedia(setOf(ephemeralId, persistedId))
            advanceUntilIdle()

            assertEquals(1, shareMediaCalls.size)
            assertEquals(setOf(ephemeralUri, persistedUri), shareMediaCalls.single().first.toSet())
            assertEquals("*/*", shareMediaCalls.single().second)
            job.cancel()
        }

    @Test
    fun `shareSingleMedia does nothing when asset cannot be resolved`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            ephemeralMediaFlow.value = emptyList()
            advanceUntilIdle()

            viewModel.shareSingleMedia("missing")
            advanceUntilIdle()

            assertTrue(shareMediaCalls.isEmpty())
            job.cancel()
        }

    @Test
    fun `shareSingleMedia uses video mime type for persisted video`() =
        runTest {
            val assetId = "perm-video"
            val persistedUri = "file:///data/user/0/com.app/files/video.mp4"
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = assetId,
                        localUri = persistedUri,
                        prompt = "test",
                        mediaType = "VIDEO",
                        createdAt = 1L,
                        albumId = "album-123",
                    ),
                ),
            )

            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            ephemeralMediaFlow.value = emptyList()
            advanceUntilIdle()

            viewModel.shareSingleMedia(assetId)
            advanceUntilIdle()

            assertEquals(listOf(listOf(persistedUri) to "video/*"), shareMediaCalls)
            job.cancel()
        }

    @Test
    fun `onEditMedia from user action attaches reference image for persisted asset`() =
        runTest {
            val assetId = "perm-1"
            val persistedUri = "file:///data/user/0/com.app/files/permanent.jpg"
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = assetId,
                        localUri = persistedUri,
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                        albumId = "album-123",
                    ),
                ),
            )

            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            ephemeralMediaFlow.value = emptyList()
            advanceUntilIdle()

            viewModel.onEditMedia(
                assetId = assetId,
                fromUserAction = true,
            )
            advanceUntilIdle()

            val settings = viewModel.uiState.value.settings as StudioImageSettingsUi
            assertEquals(persistedUri, settings.referenceImageUri)

            job.cancel()
        }

    @Test
    fun `onEditMedia from user action can be invoked repeatedly`() =
        runTest {
            val assetId = "perm-1"
            val persistedUri = "file:///data/user/0/com.app/files/permanent.jpg"
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = assetId,
                        localUri = persistedUri,
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                        albumId = "album-123",
                    ),
                ),
            )

            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            ephemeralMediaFlow.value = emptyList()
            advanceUntilIdle()

            viewModel.onEditMedia(
                assetId = assetId,
                fromUserAction = true,
            )
            advanceUntilIdle()
            viewModel.onEditMedia(
                assetId = assetId,
                fromUserAction = true,
            )
            advanceUntilIdle()

            assertEquals(listOf(assetId, assetId), getMediaByIdCalls)
            job.cancel()
        }

    @Test
    fun `onEditMedia without user action deduplicates nav re-triggers`() =
        runTest {
            val assetId = "perm-1"
            val persistedUri = "file:///data/user/0/com.app/files/permanent.jpg"
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = assetId,
                        localUri = persistedUri,
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                        albumId = "album-123",
                    ),
                ),
            )

            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            ephemeralMediaFlow.value = emptyList()
            advanceUntilIdle()

            viewModel.onEditMedia(
                assetId = assetId,
            )
            advanceUntilIdle()
            viewModel.onEditMedia(
                assetId = assetId,
            )
            advanceUntilIdle()

            assertEquals(listOf(assetId), getMediaByIdCalls)
            job.cancel()
        }

    @Test
    fun `onEditMedia without asset id does not attach reference image`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            viewModel.onEditMedia(
                assetId = null,
            )
            advanceUntilIdle()

            val settings = viewModel.uiState.value.settings as StudioImageSettingsUi
            assertNull(settings.referenceImageUri)

            assertTrue(getMediaByIdCalls.isEmpty())
            job.cancel()
        }

    @Test
    fun `onMicClick starts listening when Idle`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            viewModel.onMicClick()
            assertEquals(1, listenToSpeechCallCount)
            job.cancel()
        }

    @Test
    fun `onEditMedia with rehydration should load assets into gallery but keep prompt and settings clean`() =
        runTest {
            // Given
            val rehydrateIds = listOf("id-1")
            val rehydrateUris = listOf("file:///test.jpg")
            val rehydrateTypes = listOf("IMAGE")
            val rehydratePrompts = listOf("Rehydrated Prompt")

            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }

            // When
            viewModel.onEditMedia(
                assetId = null,
                rehydrateIds = rehydrateIds,
                rehydrateUris = rehydrateUris,
                rehydrateTypes = rehydrateTypes,
                rehydratePrompts = rehydratePrompts,
            )
            advanceUntilIdle()

            // Then
            assertEquals(1, addEphemeralMediaCalls.size)
            assertEquals("", viewModel.uiState.value.prompt)
            val settings = viewModel.uiState.value.settings as StudioImageSettingsUi
            assertNull(settings.referenceImageUri)

            job.cancel()
        }

    @Test
    fun `STU-001 active SD15 exposes exactly 512x512`() =
        runTest {
            val localConfigId = LocalModelConfigurationId("sd15-local-config")
            val localImageAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_GENERATION,
                    localConfigId = localConfigId,
                )
            defaultModelRepository.emitDefaults(listOf(localImageAssignment))
            viewModel = createViewModel()
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(listOf("512x512"), state.capabilities?.supportedImageResolutions)
            job.cancel()
        }

    @Test
    fun `STU-002 active SDXL exposes exactly 1024x1024`() =
        runTest {
            val localConfigId = LocalModelConfigurationId("sdxl-local-config")
            val localImageAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_GENERATION,
                    localConfigId = localConfigId,
                )
            defaultModelRepository.emitDefaults(listOf(localImageAssignment))

            viewModel = createViewModel()
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(listOf("1024x1024"), state.capabilities?.supportedImageResolutions)
            job.cancel()
        }

    @Test
    fun `STU-003 active SDXL exposes exact step options and default 8`() =
        runTest {
            val localConfigId = LocalModelConfigurationId("sdxl-local-config")
            val localImageAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_GENERATION,
                    localConfigId = localConfigId,
                )
            defaultModelRepository.emitDefaults(listOf(localImageAssignment))

            viewModel = createViewModel()
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(listOf(8, 12, 16, 20, 24, 30), state.capabilities?.supportedImageSteps)
            assertEquals(8, state.capabilities?.defaultImageStep)
            job.cancel()
        }

    @Test
    fun `STU-009 active Juggernaut exposes exactly 1024x1024`() =
        runTest {
            val localConfigId = LocalModelConfigurationId(ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID)
            val localImageAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_EDIT,
                    localConfigId = localConfigId,
                )
            defaultModelRepository.emitDefaults(listOf(localImageAssignment))
            mediaProviderRepository.emitProviders(emptyList())

            viewModel = createViewModel()
            viewModel.onUpdateReferenceImage("file://reference.jpg")
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(listOf("1024x1024"), state.capabilities?.supportedImageResolutions)
            job.cancel()
        }

    @Test
    fun `STU-010 active Juggernaut exposes exact step options and default 24`() =
        runTest {
            val localConfigId = LocalModelConfigurationId(ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID)
            val localImageAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_EDIT,
                    localConfigId = localConfigId,
                )
            defaultModelRepository.emitDefaults(listOf(localImageAssignment))
            mediaProviderRepository.emitProviders(emptyList())

            viewModel = createViewModel()
            viewModel.onUpdateReferenceImage("file://reference.jpg")
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(listOf(20, 22, 24, 26, 28, 30), state.capabilities?.supportedImageSteps)
            assertEquals(24, state.capabilities?.defaultImageStep)
            job.cancel()
        }

    @Test
    fun `init restores persisted non-default media type`() =
        runTest {
            uiSelectionRepository.emitSelectedStudioMediaType(MediaCapability.VIDEO)
            viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(MediaCapability.VIDEO, promptCoordinator.mediaType.value)
        }

    @Test
    fun `onMediaTypeChange persists the media type`() =
        runTest {
            viewModel.onMediaTypeChange(MediaCapability.MUSIC.toUi())
            advanceUntilIdle()

            assertEquals(listOf(MediaCapability.MUSIC), setStudioMediaTypeCalls)
        }

    @Test
    fun `generate records handler error and surfaces start failure when dispatch throws`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            dispatcher.startFailure = RuntimeException("dispatch boom")
            viewModel.onPromptChange("sunset mountains")
            viewModel.generate()
            advanceUntilIdle()

            assertEquals("Failed to start generation. Please try again.", viewModel.uiState.value.error)
            assertEquals(listOf("studio.generation.begin"), errorHandler.handledOperationNames)
            assertEquals(listOf(FailureClassification.EXPECTED), errorHandler.handledClassifications)
            assertEquals(listOf("dispatch boom"), errorHandler.handledMessages)
            assertEquals(listOf("Failed to start generation. Please try again."), errorHandler.handledUserMessages)
            job.cancel()
        }

    @Test
    fun `unconfigured image model exposes false isImageGenerationConfigured and generate is a no-op`() =
        runTest {
            defaultModelRepository.emitDefaults(emptyList())
            mediaProviderRepository.emitProviders(emptyList())
            viewModel = createViewModel()
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isImageGenerationConfigured)
            assertNull(viewModel.uiState.value.activeModelDisplayName)

            viewModel.onPromptChange("unconfigured prompt")
            viewModel.generate()
            advanceUntilIdle()

            assertTrue(startGenerationPrompts.isEmpty())
            assertFalse(viewModel.uiState.value.isGenerating)
            assertNull(viewModel.uiState.value.error)
            job.cancel()
        }

    @Test
    fun `reference image with unassigned image edit slot reports unconfigured even when image generation default exists`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isImageGenerationConfigured)

            viewModel.onUpdateReferenceImage("file://reference.jpg")
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isImageGenerationConfigured)

            viewModel.onPromptChange("edit without edit model")
            viewModel.generate()
            advanceUntilIdle()

            assertTrue(startGenerationPrompts.isEmpty())
            assertFalse(viewModel.uiState.value.isGenerating)
            assertNull(viewModel.uiState.value.error)
            job.cancel()
        }

    @Test
    fun `local image pack assignment sets isImageGenerationConfigured true`() =
        runTest {
            val localAssignment =
                DefaultModelAssignment(
                    modelType = ModelType.IMAGE_GENERATION,
                    localConfigId = LocalModelConfigurationId("sd15-local-config"),
                )
            defaultModelRepository.emitDefaults(listOf(localAssignment))
            mediaProviderRepository.emitProviders(emptyList())
            viewModel = createViewModel()
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.isImageGenerationConfigured)
            job.cancel()
        }

    @Test
    fun `cloud media provider assignment sets isImageGenerationConfigured true`() =
        runTest {
            val job =
                backgroundScope.launch(testDispatcher) {
                    viewModel.uiState.collect {}
                }
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.isImageGenerationConfigured)
            job.cancel()
        }
}
