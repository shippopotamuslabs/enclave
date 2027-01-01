package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class MediaProvidersCoordinatorTest {
    private val apiProviderUseCases = FakeSettingsApiProviderUseCases()
    private val mediaUseCases = FakeSettingsMediaUseCases()
    private val fetchApiProviderModelDetailUseCase =
        com.browntowndev.enclave.core.testing
            .FakeFetchApiProviderModelDetailUseCase()
    private val errorHandler = FakeViewModelErrorHandler()

    private lateinit var coordinator: MediaProvidersCoordinator

    @BeforeEach
    fun setup() {
        coordinator =
            MediaProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                mediaUseCases = mediaUseCases,
                fetchApiProviderModelDetailUseCase = fetchApiProviderModelDetailUseCase,
                errorHandler = errorHandler,
                enrollVaultCredentialByServerIdUseCase =
                    com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCaseImpl(
                        com.browntowndev.enclave.core.testing
                            .FakeByokVaultPort(),
                    ),
                deleteByokVaultCredentialUseCase =
                    com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl(
                        com.browntowndev.enclave.core.testing
                            .FakeByokVaultPort(),
                    ),
            )
    }

    @Test
    fun `onShowMediaProvidersSheet updates sheet visibility`() =
        runTest {
            val mediaState = MutableStateFlow(MediaProvidersTransientState())

            coordinator.onShowMediaProvidersSheet(mediaState, show = true)

            assertTrue(mediaState.value.isSheetOpen)
        }

    @Test
    fun `onStartCreateMediaProviderAsset seeds image draft`() =
        runTest {
            val mediaState = MutableStateFlow(MediaProvidersTransientState())

            coordinator.onStartCreateMediaProviderAsset(mediaState)

            assertEquals(MediaCapability.IMAGE.toAssignmentUi(), mediaState.value.assetDraft?.capability)
            assertEquals(ApiProvider.OPENAI.toAssignmentUi(), mediaState.value.assetDraft?.provider)
        }

    @Test
    fun `onSelectMediaProviderAsset clears api key`() =
        runTest {
            val mediaState = MutableStateFlow(MediaProvidersTransientState())
            val apiState = MutableStateFlow(ApiProvidersTransientState())
            val currentApiKey = MutableStateFlow("secret")
            val asset =
                MediaProviderAssetUi(
                    provider = ApiProvider.OPENAI.toAssignmentUi(),
                    capability = MediaCapability.IMAGE.toAssignmentUi(),
                )

            coordinator.onSelectMediaProviderAsset(this, mediaState, apiState, currentApiKey, asset)

            assertEquals(asset, mediaState.value.selectedAsset)
            assertEquals("", currentApiKey.value)
        }

    @Test
    fun `onSaveMediaProvider reuses selected BYOK credential alias when api key is blank`() =
        runTest {
            val mediaState =
                MutableStateFlow(
                    MediaProvidersTransientState(
                        assetDraft =
                            MediaProviderAssetUi(
                                displayName = "OpenAI Images",
                                provider = ApiProvider.OPENAI.toAssignmentUi(),
                                capability = MediaCapability.IMAGE.toAssignmentUi(),
                                modelName = "dall-e-3",
                            ),
                        selectedReusableApiCredentialAlias = "openai",
                    ),
                )
            val currentApiKey = MutableStateFlow("")
            val assignmentsUseCases = FakeSettingsAssignmentUseCases()

            coordinator.onSaveMediaProvider(
                scope = this,
                mediaState = mediaState,
                currentApiKey = currentApiKey,
                assignmentsUseCases = assignmentsUseCases,
                onSuccess = {},
            )
            advanceUntilIdle()

            assertEquals(1, mediaUseCases.saveMediaProvider.calls.size)
            assertEquals(
                "openai",
                mediaUseCases.saveMediaProvider.calls
                    .single()
                    .first.credentialAlias,
            )
            assertEquals(
                null,
                mediaUseCases.saveMediaProvider.calls
                    .single()
                    .second,
            )
        }

    @Test
    fun `onFetchMediaModels for FAL music keeps models with audio-generation metadata`() =
        runTest {
            val mediaState =
                MutableStateFlow(
                    MediaProvidersTransientState(
                        assetDraft =
                            MediaProviderAssetUi(
                                provider = ApiProvider.FAL.toAssignmentUi(),
                                capability = MediaCapability.MUSIC.toAssignmentUi(),
                                credentialAlias = "alias",
                            ),
                    ),
                )
            val currentApiKey = MutableStateFlow("api-key")

            // ENC-950: music candidacy follows discovered audio-generation
            // metadata, never model-id substrings. Fixture ids are sample
            // data; the flag carries the candidacy decision.
            val discoveredModels =
                listOf(
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "fal-ai/stable-audio",
                        isAudioGenerationCapable = true,
                    ),
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "fal-ai/elevenlabs/tts/turbo-v2.5",
                        isAudioGenerationCapable = false,
                    ),
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "fal-ai/minimax/speech-02-hd",
                        isAudioGenerationCapable = false,
                    ),
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "fal-ai/ace-step",
                        isAudioGenerationCapable = true,
                    ),
                )

            val mockScope =
                com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope(
                    provider = ApiProvider.FAL,
                    baseUrl = "",
                    credentialAlias = "alias",
                )

            apiProviderUseCases.discoverApiModels.result =
                com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult(
                    models = discoveredModels,
                    scope = mockScope,
                )

            coordinator.onFetchMediaModels(
                scope = this,
                mediaState = mediaState,
                currentApiKey = currentApiKey,
            )

            advanceUntilIdle()

            // Verify only audio-generation-capable models remain (stable-audio, ace-step)
            val resultModels = mediaState.value.discoveredApiModels
            assertEquals(2, resultModels.size)
            assertTrue(resultModels.any { it.id == "fal-ai/stable-audio" })
            assertTrue(resultModels.any { it.id == "fal-ai/ace-step" })
        }

    @Test
    fun `onFetchMediaModels keeps full image catalog when draft already has saved tasks`() =
        runTest {
            val mediaState =
                MutableStateFlow(
                    MediaProvidersTransientState(
                        assetDraft =
                            MediaProviderAssetUi(
                                provider = ApiProvider.FAL.toAssignmentUi(),
                                capability = MediaCapability.IMAGE.toAssignmentUi(),
                                modelName = "fal-ai/recraft/v3",
                                tasks =
                                    setOf(
                                        com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_IMAGE
                                            .toAssignmentUi(),
                                    ),
                                credentialAlias = "alias",
                            ),
                    ),
                )
            val currentApiKey = MutableStateFlow("api-key")
            val discoveredModels =
                listOf(
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "fal-ai/recraft/v3",
                        isImageGenerationCapable = true,
                        tasks = setOf(com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_IMAGE),
                    ),
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "fal-ai/flux-pro/kontext",
                        isImageGenerationCapable = true,
                        tasks =
                            setOf(
                                com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_IMAGE,
                                com.browntowndev.enclave.domain.model.config.MediaTask.EDIT_IMAGE,
                            ),
                    ),
                )

            apiProviderUseCases.discoverApiModels.result =
                com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult(
                    models = discoveredModels,
                    scope =
                        com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope(
                            provider = ApiProvider.FAL,
                            baseUrl = "",
                            credentialAlias = "alias",
                        ),
                )

            coordinator.onFetchMediaModels(
                scope = this,
                mediaState = mediaState,
                currentApiKey = currentApiKey,
            )
            advanceUntilIdle()

            assertEquals(2, mediaState.value.discoveredApiModels.size)
        }

    // ENC-950: the id-based isFalTts/isFalMusic candidate extensions are
    // deleted; candidacy is metadata-based (see filterMediaModels tests).

    @Test
    fun `filterMediaModels narrows image discovery by draft tasks when known`() {
        val models =
            listOf(
                com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                    id = "fal-ai/recraft/v3",
                    isImageGenerationCapable = true,
                    tasks = setOf(com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_IMAGE),
                ),
                com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                    id = "fal-ai/flux-pro/kontext",
                    isImageGenerationCapable = true,
                    tasks =
                        setOf(
                            com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_IMAGE,
                            com.browntowndev.enclave.domain.model.config.MediaTask.EDIT_IMAGE,
                        ),
                ),
            )

        val result =
            ApiProviderModelPolicy.filterMediaModels(
                models = models,
                capability = com.browntowndev.enclave.domain.model.config.MediaCapability.IMAGE,
                requiredTasks = setOf(com.browntowndev.enclave.domain.model.config.MediaTask.EDIT_IMAGE),
            )

        assertEquals(1, result.size)
        assertEquals("fal-ai/flux-pro/kontext", result.single().id)
    }

    @Test
    fun `filterMediaModels FAL MUSIC follows audio-generation metadata`() {
        // ENC-950: fixture flags carry candidacy; ids are sample data only.
        val models =
            listOf(
                com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                    id = "fal-ai/stable-audio",
                    isAudioGenerationCapable = true,
                ),
                com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                    id = "fal-ai/ace-step",
                    isAudioGenerationCapable = true,
                ),
                com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                    id = "fal-ai/minimax/speech-02-hd",
                    isAudioGenerationCapable = false,
                ),
                com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                    id = "fal-ai/elevenlabs/tts/turbo-v2.5",
                    isAudioGenerationCapable = false,
                ),
            )

        val result = ApiProviderModelPolicy.filterMediaModels(models, MediaCapability.MUSIC)

        assertEquals(2, result.size)
        assertTrue(result.any { it.id == "fal-ai/stable-audio" })
        assertTrue(result.any { it.id == "fal-ai/ace-step" })
        assertTrue(result.none { it.id == "fal-ai/minimax/speech-02-hd" })
        assertTrue(result.none { it.id == "fal-ai/elevenlabs/tts/turbo-v2.5" })
    }

    private fun mediaAsset(
        id: String = "",
        provider: ApiProvider = ApiProvider.OPENAI,
        capability: MediaCapability = MediaCapability.IMAGE,
        tasks: Set<MediaTask> = emptySet(),
        modelName: String = "",
        credentialAlias: String = "",
        useAsDefault: Boolean = false,
        displayName: String = "",
    ) = MediaProviderAssetUi(
        id = id,
        displayName = displayName,
        provider = provider.toAssignmentUi(),
        capability = capability.toAssignmentUi(),
        tasks = tasks.map { it.toAssignmentUi() }.toSet(),
        modelName = modelName,
        credentialAlias = credentialAlias,
        useAsDefault = useAsDefault,
    )

    private fun oldApiState() =
        ApiProvidersTransientState(
            discoveredApiModels = listOf(DiscoveredApiModel(id = "old")),
            discoveredApiModelScope = ApiModelDiscoveryScope(ApiProvider.OPENAI, "", null),
        )

    @Test
    @Tag("characterization")
    fun `fetch passes selected model and reusable credential ahead of draft alias`() =
        runTest {
            val state =
                MutableStateFlow(
                    MediaProvidersTransientState(
                        assetDraft = mediaAsset(modelName = "dall-e-3", credentialAlias = "draft-alias"),
                        selectedReusableApiCredentialAlias = "reuse",
                    ),
                )
            apiProviderUseCases.discoverApiModels.result =
                ApiModelDiscoveryResult(
                    listOf(DiscoveredApiModel(id = "dall-e-3", isImageGenerationCapable = true)),
                    ApiModelDiscoveryScope(ApiProvider.OPENAI, "", "reuse"),
                )
            coordinator.onFetchMediaModels(this, state, MutableStateFlow("api-key"))
            advanceUntilIdle()
            assertEquals(
                ApiModelDiscoveryRequest(ApiProvider.OPENAI, "api-key", "reuse", null, "dall-e-3"),
                apiProviderUseCases.discoverApiModels.calls.single(),
            )
            assertFalse(state.value.isDiscoveringApiModels)
        }

    @Test
    @Tag("characterization")
    fun `select clears reusable credential and api-state discovery then fetches with asset alias`() =
        runTest {
            val state =
                MutableStateFlow(
                    MediaProvidersTransientState(
                        selectedReusableApiCredentialAlias = "reuse",
                        selectedReusableApiCredentialName = "Reuse",
                    ),
                )
            val apiState = MutableStateFlow(oldApiState())
            val asset = mediaAsset(id = "media-9", credentialAlias = "alias9")
            coordinator.onSelectMediaProviderAsset(this, state, apiState, MutableStateFlow("secret"), asset)
            advanceUntilIdle()
            assertEquals(asset, state.value.selectedAsset)
            assertNull(state.value.selectedReusableApiCredentialAlias)
            assertNull(state.value.selectedReusableApiCredentialName)
            assertTrue(apiState.value.discoveredApiModels.isEmpty())
            assertNull(apiState.value.discoveredApiModelScope)
            assertEquals(
                "alias9",
                apiProviderUseCases.discoverApiModels.calls
                    .single()
                    .credentialAlias,
            )
        }

    @Test
    @Tag("characterization")
    fun `fieldChange marking saved asset default sets every task slot without refetch`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            val draft = mediaAsset(id = "media-9", tasks = setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE))
            val state = MutableStateFlow(MediaProvidersTransientState(assetDraft = draft))
            coordinator.onMediaAssetFieldChange(
                session =
                    MediaProviderEditingSession(
                        scope = this,
                        mediaState = state,
                        apiState = MutableStateFlow(ApiProvidersTransientState()),
                        currentApiKey = MutableStateFlow("k"),
                    ),
                assignments,
                draft.copy(useAsDefault = true),
            )
            advanceUntilIdle()
            assertEquals(
                setOf(ModelType.IMAGE_GENERATION, ModelType.IMAGE_EDIT),
                assignments.setDefaultModel.calls
                    .map { it.modelType }
                    .toSet(),
            )
            assertTrue(
                assignments.setDefaultModel.calls.all {
                    it.target ==
                        com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                            .Media(MediaProviderId("media-9"))
                },
            )
            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
        }

    @Test
    @Tag("characterization")
    fun `fieldChange unmarking saved default clears the previous draft task slots`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            val draft = mediaAsset(id = "media-9", tasks = setOf(MediaTask.TEXT_TO_IMAGE), useAsDefault = true)
            val state = MutableStateFlow(MediaProvidersTransientState(assetDraft = draft))
            coordinator.onMediaAssetFieldChange(
                session =
                    MediaProviderEditingSession(
                        scope = this,
                        mediaState = state,
                        apiState = MutableStateFlow(ApiProvidersTransientState()),
                        currentApiKey = MutableStateFlow("k"),
                    ),
                assignments,
                draft.copy(useAsDefault = false),
            )
            advanceUntilIdle()
            assertEquals(listOf(ModelType.IMAGE_GENERATION), assignments.clearDefaultModel.calls)
            assertTrue(assignments.setDefaultModel.calls.isEmpty())
        }

    @Test
    @Tag("characterization")
    fun `fieldChange capability change clears api-state discovery and refetches`() =
        runTest {
            val apiState = MutableStateFlow(oldApiState())
            val draft = mediaAsset()
            val state =
                MutableStateFlow(
                    MediaProvidersTransientState(assetDraft = draft, selectedReusableApiCredentialAlias = "reuse"),
                )
            coordinator.onMediaAssetFieldChange(
                session =
                    MediaProviderEditingSession(
                        scope = this,
                        mediaState = state,
                        apiState = apiState,
                        currentApiKey = MutableStateFlow("k"),
                    ),
                FakeSettingsAssignmentUseCases(),
                draft.copy(capability = MediaCapability.VIDEO.toAssignmentUi()),
            )
            advanceUntilIdle()
            assertEquals("reuse", state.value.selectedReusableApiCredentialAlias)
            assertTrue(apiState.value.discoveredApiModels.isEmpty())
            assertNull(apiState.value.discoveredApiModelScope)
            assertEquals(1, apiProviderUseCases.discoverApiModels.calls.size)
        }

    @Test
    @Tag("characterization")
    fun `fieldChange FAL modelName change enriches draft tasks from model detail`() =
        runTest {
            val draft = mediaAsset(provider = ApiProvider.FAL, credentialAlias = "alias")
            val state = MutableStateFlow(MediaProvidersTransientState(assetDraft = draft))
            fetchApiProviderModelDetailUseCase.detail =
                DiscoveredApiModel(
                    id = "fal-ai/flux-pro/kontext",
                    isImageGenerationCapable = true,
                    tasks = setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE),
                )
            coordinator.onMediaAssetFieldChange(
                session =
                    MediaProviderEditingSession(
                        scope = this,
                        mediaState = state,
                        apiState = MutableStateFlow(ApiProvidersTransientState()),
                        currentApiKey = MutableStateFlow("k"),
                    ),
                FakeSettingsAssignmentUseCases(),
                draft.copy(modelName = "fal-ai/flux-pro/kontext"),
            )
            advanceUntilIdle()
            assertEquals(1, fetchApiProviderModelDetailUseCase.calls.size)
            assertEquals(
                setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE).map { it.toAssignmentUi() }.toSet(),
                state.value.assetDraft?.tasks,
            )
            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
        }

    @Test
    @Tag("characterization")
    fun `fieldChange FAL model detail throw records discovery error type (ENC-1184)`() =
        runTest {
            val draft = mediaAsset(provider = ApiProvider.FAL, credentialAlias = "alias")
            val state = MutableStateFlow(MediaProvidersTransientState(assetDraft = draft))
            fetchApiProviderModelDetailUseCase.failure = ProvidedInferenceException.Unauthenticated()
            val scope = CoroutineScope(coroutineContext + SupervisorJob())

            coordinator.onMediaAssetFieldChange(
                session =
                    MediaProviderEditingSession(
                        scope = scope,
                        mediaState = state,
                        apiState = MutableStateFlow(ApiProvidersTransientState()),
                        currentApiKey = MutableStateFlow("k"),
                    ),
                FakeSettingsAssignmentUseCases(),
                draft.copy(modelName = "fal-ai/flux-pro/kontext"),
            )
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single { it.operationName == "settings.providers.media.modelDetails.fetch" }
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, request.errorType)
            assertEquals("Failed to fetch fal.ai model details", request.devMessage)
        }

    @Test
    @Tag("characterization")
    fun `save with typed fal key enrolls into the vault and sets default slots from returned id`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            val draft =
                mediaAsset(
                    id = "media-9",
                    displayName = "FAL Images",
                    provider = ApiProvider.FAL,
                    tasks = setOf(MediaTask.TEXT_TO_IMAGE),
                    modelName = "fal-ai/flux-pro/kontext",
                    credentialAlias = "draft-alias",
                    useAsDefault = true,
                )
            val state = MutableStateFlow(MediaProvidersTransientState(assetDraft = draft, selectedReusableApiCredentialAlias = "reuse"))
            var succeeded = false
            coordinator.onSaveMediaProvider(this, state, MutableStateFlow("typed"), assignments) { succeeded = true }
            advanceUntilIdle()
            val (saved, savedApiKey) = mediaUseCases.saveMediaProvider.calls.single()
            assertEquals("vaulted:cred-server-1", saved.credentialAlias)
            assertNull(savedApiKey)
            assertEquals(setOf(MediaTask.TEXT_TO_IMAGE), saved.tasks)
            assertEquals(listOf(ModelType.IMAGE_GENERATION), assignments.setDefaultModel.calls.map { it.modelType })
            assertEquals(
                com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                    .Media(MediaProviderId("media-9")),
                assignments.setDefaultModel.calls
                    .single()
                    .target,
            )
            assertEquals(MediaProvidersTransientState(), state.value)
            assertTrue(succeeded)
        }

    @Test
    @Tag("characterization")
    fun `save default failure retains draft, skips onSuccess and routes error`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            assignments.setDefaultModel.outcomeToReturn = SetDefaultModelOutcome.InvalidAssignment("rejected")
            val draft = mediaAsset(id = "media-9", useAsDefault = true)
            val state = MutableStateFlow(MediaProvidersTransientState(assetDraft = draft))
            var succeeded = false
            val scope = CoroutineScope(coroutineContext + SupervisorJob())
            coordinator.onSaveMediaProvider(scope, state, MutableStateFlow("k"), assignments) { succeeded = true }
            advanceUntilIdle()
            assertEquals(draft, state.value.assetDraft)
            assertFalse(succeeded)
            assertTrue(errorHandler.handledOperationNames.contains("settings.providers.media.save"))
            val request = errorHandler.handledRequests.single { it.operationName == "settings.providers.media.save" }
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to save media provider", request.devMessage)
        }

    @Test
    @Tag("characterization")
    fun `delete removes provider without any default-slot pre-step`() =
        runTest {
            coordinator.onDeleteMediaProviderAsset(this, MediaProviderId("media-9"))
            advanceUntilIdle()
            assertEquals(listOf(MediaProviderId("media-9")), mediaUseCases.deleteMediaProvider.calls)
            assertTrue(errorHandler.handledOperationNames.isEmpty())
        }
}
