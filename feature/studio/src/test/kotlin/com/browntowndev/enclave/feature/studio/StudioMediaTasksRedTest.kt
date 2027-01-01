package com.browntowndev.enclave.feature.studio

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import app.cash.turbine.test
import com.browntowndev.enclave.application.port.media.SpeechState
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
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeShareMediaPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeUiSelectionRepository
import com.browntowndev.enclave.core.ui.component.FullscreenMediaAction
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.util.SystemClock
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class StudioMediaTasksRedTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val shareMediaPort = FakeShareMediaPort()
    private val studioRepository = FakeStudioPort()
    private val defaultModelRepository = FakeDefaultModelPort()
    private val mediaProviderRepository = FakeMediaProviderPort()
    private val localModelRepository = FakeLocalModelPort()
    private val resolveMediaProviderCapabilitiesUseCase =
        FakeResolveMediaProviderCapabilitiesUseCase(
            ProviderCapabilities(
                supportedAspectRatios = AspectRatio.entries.toList(),
                supportedImageQualities = listOf(GenerationQuality.SPEED),
                supportedVideoQualities = listOf(GenerationQuality.SPEED),
                supportedVideoResolutions = listOf("480p"),
                supportedVideoDurations = listOf(5),
                supportsVideo = false,
            ),
        )
    private val listenToSpeechUseCase = FakeListenToSpeechUseCase()
    private val chatUseCases = FakeChatUseCases(listenToSpeechUseCase)
    private val playbackController = FakeTtsPlaybackController()
    private val dispatcher = FakeStudioGenerationDispatcher()
    private val ephemeralMediaFlow get() = studioRepository.ephemeralState
    private val generationErrorFlow get() = studioRepository.generationErrorState
    private val speechEvents get() = listenToSpeechUseCase.events

    private val seenCapabilityProviderIds: List<String?>
        get() = resolveMediaProviderCapabilitiesUseCase.calls.map { it.first?.id?.value }

    private lateinit var generationCoordinator: StudioGenerationCoordinator
    private lateinit var viewModel: MultimodalViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        studioRepository.emitMedia(listOf(referenceAsset()))
        generationCoordinator =
            StudioGenerationCoordinator(
                StudioGenerationSession(studioRepository, dispatcher),
                OperationOutcomeEmitter(telemetry = FakeTelemetry(), clock = SystemClock()),
            )
        viewModel = createViewModel()
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `VM-01 image mode resolves IMAGE_EDIT when reference is attached`() =
        runTest {
            val imageProvider = mediaProvider("text-to-image", MediaCapability.IMAGE)
            val editProvider = mediaProvider("image-edit", MediaCapability.IMAGE)
            defaultModelRepository.emitDefaults(
                listOf(
                    default(ModelType.IMAGE_GENERATION, imageProvider.id),
                    default(ModelType.IMAGE_EDIT, editProvider.id),
                ),
            )
            mediaProviderRepository.emitProviders(listOf(imageProvider, editProvider))

            viewModel.uiState.test {
                awaitItem()
                viewModel.promptSettingsActions.onUpdateReferenceImage("file://reference.png")
                advanceUntilIdle()

                assertEquals("image-edit", seenCapabilityProviderIds.last())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `VM-02 task-flag state reflects edit and image-to-video defaults`() =
        runTest {
            defaultModelRepository.emitDefaults(
                listOf(
                    default(ModelType.IMAGE_EDIT, MediaProviderId("image-edit")),
                    default(ModelType.IMAGE_TO_VIDEO, MediaProviderId("image-to-video")),
                ),
            )

            viewModel.uiState.test {
                val state = awaitItem()

                assertTrue(state.booleanFlag("hasImageEditModel"))
                assertTrue(state.booleanFlag("hasImageToVideoModel"))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `VM-02b local image edit default enables reference image affordance`() =
        runTest {
            defaultModelRepository.emitDefaults(
                listOf(
                    DefaultModelAssignment(
                        modelType = ModelType.IMAGE_EDIT,
                        localConfigId = LocalModelConfigurationId("sdxl-local-config"),
                    ),
                ),
            )

            viewModel.uiState.test {
                val state = awaitItem()

                assertTrue(state.booleanFlag("hasImageEditModel"))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `VM-03 absent image-to-video default yields false task flags`() =
        runTest {
            defaultModelRepository.emitDefaults(emptyList())

            viewModel.uiState.test {
                val state = awaitItem()

                assertFalse(state.booleanFlag("hasImageEditModel"))
                assertFalse(state.booleanFlag("hasImageToVideoModel"))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `VM-04 animate without image-to-video default emits error and skips generation`() =
        runTest {
            defaultModelRepository.emitDefaults(listOf(default(ModelType.VIDEO_GENERATION, MediaProviderId("text-to-video"))))

            viewModel.uiState.test {
                val initialState = awaitItem()
                assertEquals(VideoGenerationState.Idle, initialState.videoGenerationState)

                viewModel.mediaAlbumActions.onAnimateMedia(
                    assetId = "asset-1",
                    autoAnimate = true,
                )
                advanceUntilIdle()

                val errorState = awaitItem()
                assertEquals(
                    VideoGenerationState.Error(
                        sourceAssetId = "asset-1",
                        message = "No image-to-video model is set. Choose one in Settings to animate.",
                    ),
                    errorState.videoGenerationState,
                )
                cancelAndIgnoreRemainingEvents()
            }

            assertTrue(dispatcher.startedCalls.isEmpty())
        }

    @Test
    fun `COORD-01 coordinator blocks detail video generation without image-to-video default`() =
        runTest {
            generationCoordinator.startDetailVideoGeneration(referenceAsset(), hasImageToVideoModel = false)

            assertTrue(dispatcher.startedCalls.isEmpty())
            assertEquals(
                VideoGenerationState.Error(
                    sourceAssetId = "asset-1",
                    message = "No image-to-video model is set. Choose one in Settings to animate.",
                ),
                generationCoordinator.videoGenerationState.value,
            )
        }

    @Test
    fun `UI-01 image reference picker shown but disabled without edit model`() {
        composeReferenceDock(mediaType = MediaCapability.IMAGE, hasImageEditModel = false)

        composeExtension.onNodeWithContentDescription("Reference image").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Reference image").assertIsNotEnabled()
        composeExtension.onNodeWithText(STUDIO_REFERENCE_IMAGE_EDIT_UNAVAILABLE).assertDoesNotExist()
    }

    @Test
    fun `UI-02 image reference picker shown when edit model is present`() {
        composeReferenceDock(mediaType = MediaCapability.IMAGE)

        composeExtension.onNodeWithContentDescription("Reference image").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Reference image").assertIsEnabled()
    }

    @Test
    fun `UI-03 video reference picker shown but disabled without image-to-video model`() {
        composeReferenceDock(mediaType = MediaCapability.VIDEO, hasImageToVideoModel = false)

        composeExtension.onNodeWithContentDescription("Reference image").assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Reference image").assertIsNotEnabled()
        composeExtension.onNodeWithText(STUDIO_REFERENCE_I2V_UNAVAILABLE).assertDoesNotExist()
    }

    @Test
    fun `UI-04 animate disabled with exact image-to-video tooltip`() {
        val actions = studioDetailActions(hasImageToVideoModel = false)
        val animate = actions.single { it.label == "Animate" }
        val quickAnimate = actions.single { it.label == "Quick Animate" }

        assertFalse(animate.enabled)
        assertFalse(quickAnimate.enabled)
        assertEquals(
            "Your video model only supports text-to-video. Set an image-to-video model in Settings to animate.",
            animate.disabledTooltip,
        )
        assertEquals(
            "Your video model only supports text-to-video. Set an image-to-video model in Settings to animate.",
            quickAnimate.disabledTooltip,
        )
    }

    @Test
    fun `UI-05 animate enabled when image-to-video model is present`() {
        val actions = studioDetailActions(hasImageToVideoModel = true)
        val animate = actions.single { it.label == "Animate" }
        val quickAnimate = actions.single { it.label == "Quick Animate" }

        assertTrue(animate.enabled)
        assertTrue(quickAnimate.enabled)
        assertNull(animate.disabledTooltip)
        assertNull(quickAnimate.disabledTooltip)
    }

    private fun createViewModel(): MultimodalViewModel =
        MultimodalViewModelTestSupport.createViewModel(
            defaultModelRepository = defaultModelRepository,
            mediaProviderRepository = mediaProviderRepository,
            localModelRepository = localModelRepository,
            studioRepository = studioRepository,
            shareMediaPort = shareMediaPort,
            playbackController = playbackController,
            dispatcher = dispatcher,
            listenToSpeechUseCase = listenToSpeechUseCase,
            resolveMediaProviderCapabilitiesUseCase = resolveMediaProviderCapabilitiesUseCase,
            generationCoordinator = generationCoordinator,
        )

    private fun composeReferenceDock(
        mediaType: MediaCapability,
        hasImageEditModel: Boolean = true,
        hasImageToVideoModel: Boolean = true,
    ) {
        composeExtension.setContent {
            EnclaveTheme {
                StudioInputDock(
                    state =
                        StudioDockState(
                            prompt = "",
                            speechState = SpeechState.Idle.toUi(),
                            mediaType = mediaType.toUi(),
                            referenceImageUri = null,
                            referenceMediaType = null,
                            isGenerating = false,
                            isContinualGenerationActive = false,
                            hasImageEditModel = hasImageEditModel,
                            hasImageToVideoModel = hasImageToVideoModel,
                            isImageGenerationConfigured = true,
                        ),
                    callbacks =
                        StudioDockCallbacks(
                            onPromptChange = {},
                            onReferenceImageClick = {},
                            onClearReferenceImage = {},
                            onMicClick = {},
                            onGenerateClick = {},
                            onNavigateToSettings = {},
                        ),
                )
            }
        }
    }

    private fun StudioUiState.booleanFlag(name: String): Boolean {
        val field = StudioUiState::class.java.declaredFields.single { it.name == name }
        field.isAccessible = true
        return field.get(this) as Boolean
    }

    private fun studioDetailActions(hasImageToVideoModel: Boolean): List<FullscreenMediaAction> =
        studioDetailActions(
            asset =
                StudioMediaUi(
                    id = "image-1",
                    localUri = "file://image.png",
                    prompt = "Prompt",
                    mediaType = AlbumMediaTypeUi.IMAGE,
                    createdAt = 1L,
                ),
            hasImageToVideoModel = hasImageToVideoModel,
            callbacks =
                StudioDetailActionCallbacks(
                    onEdit = {},
                    onAnimate = { _: Boolean -> },
                    onSave = {},
                    onShare = {},
                    onDelete = {},
                ),
        )

    private fun default(
        modelType: ModelType,
        mediaProviderId: MediaProviderId,
    ): DefaultModelAssignment =
        DefaultModelAssignment(
            modelType = modelType,
            mediaProviderId = mediaProviderId,
        )

    private fun mediaProvider(
        id: String,
        capability: MediaCapability,
    ): MediaProviderAsset =
        MediaProviderAsset(
            id = MediaProviderId(id),
            displayName = id,
            provider = ApiProvider.FAL,
            capability = capability,
            modelName = "fal-ai/$id",
            credentialAlias = "alias",
        )

    private fun referenceAsset(): StudioMediaAsset =
        StudioMediaAsset(
            id = "asset-1",
            localUri = "file://reference.png",
            prompt = "Animate",
            mediaType = MediaCapability.IMAGE.name,
            createdAt = 1L,
        )
}
