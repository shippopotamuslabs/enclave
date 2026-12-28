package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class LiveVoiceProvidersCoordinatorTest {
    private val apiProviderUseCases = FakeSettingsApiProviderUseCases()
    private val liveVoiceUseCases = FakeSettingsLiveVoiceUseCases()
    private val errorHandler = FakeViewModelErrorHandler()

    private lateinit var coordinator: LiveVoiceProvidersCoordinator

    @BeforeEach
    fun setUp() {
        coordinator =
            LiveVoiceProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                liveVoiceUseCases = liveVoiceUseCases,
                errorHandler = errorHandler,
            )
    }

    @Test
    @DisplayName("LV-SETTINGS-COORD-001: onShowLiveVoiceProvidersSheet sets isSheetOpen")
    fun lvSettingsCoord001_showSheet() =
        runTest {
            val liveVoiceState = MutableStateFlow(LiveVoiceProvidersTransientState())

            coordinator.onShowLiveVoiceProvidersSheet(liveVoiceState, show = true)

            assertTrue(liveVoiceState.value.isSheetOpen)
        }

    @Test
    @DisplayName("LV-SETTINGS-COORD-002: onStartCreateLiveVoiceProviderAsset seeds GOOGLE draft")
    fun lvSettingsCoord002_startCreateSeedsGoogleDraft() =
        runTest {
            val liveVoiceState = MutableStateFlow(LiveVoiceProvidersTransientState())

            coordinator.onStartCreateLiveVoiceProviderAsset(liveVoiceState)

            assertNull(liveVoiceState.value.selectedAsset)
            assertEquals(ApiProvider.GOOGLE.toAssignmentUi(), liveVoiceState.value.assetDraft?.provider)
        }

    @Test
    @DisplayName(
        "LV-SETTINGS-COORD-003: deleting assigned LIVE_VOICE default clears slot before provider delete",
    )
    fun lvSettingsCoord003_deleteAssignedDefaultClearsSlotBeforeProvider() =
        runTest {
            val providerId = LiveVoiceProviderId("live-voice-1")
            val operationOrder = mutableListOf<String>()
            val clearDefaultModelUseCase = FakeClearDefaultModelUseCase()
            val deleteLiveVoiceProviderUseCase = liveVoiceUseCases.deleteLiveVoiceProvider
            val assignmentsUseCases =
                FakeSettingsAssignmentUseCases(
                    getDefaultModels =
                        FakeGetDefaultModelsUseCase().apply {
                            flow =
                                flowOf(
                                    listOf(
                                        DefaultModelAssignment(
                                            modelType = ModelType.LIVE_VOICE,
                                            liveVoiceProviderId = providerId,
                                        ),
                                    ),
                                )
                        },
                    clearDefaultModel = clearDefaultModelUseCase,
                )
            clearDefaultModelUseCase.onInvoke = { operationOrder.add("clearDefault") }
            deleteLiveVoiceProviderUseCase.onInvoke = { operationOrder.add("deleteProvider") }

            coordinator.onDeleteLiveVoiceProviderAsset(
                scope = this,
                id = providerId,
                assignmentsUseCases = assignmentsUseCases,
            )
            advanceUntilIdle()

            assertEquals(listOf("clearDefault", "deleteProvider"), operationOrder)
            assertEquals(listOf(ModelType.LIVE_VOICE), clearDefaultModelUseCase.calls)
            assertEquals(listOf(providerId), deleteLiveVoiceProviderUseCase.calls)
        }

    @Test
    @DisplayName("LV-SETTINGS-COORD-004: deleting non-default provider skips clearDefaultModel")
    fun lvSettingsCoord004_deleteNonDefaultProviderSkipsClear() =
        runTest {
            val providerId = LiveVoiceProviderId("live-voice-1")
            val otherDefaultId = LiveVoiceProviderId("live-voice-2")
            val clearDefaultModelUseCase = FakeClearDefaultModelUseCase()
            val deleteLiveVoiceProviderUseCase = liveVoiceUseCases.deleteLiveVoiceProvider
            val assignmentsUseCases =
                FakeSettingsAssignmentUseCases(
                    getDefaultModels =
                        FakeGetDefaultModelsUseCase().apply {
                            flow =
                                flowOf(
                                    listOf(
                                        DefaultModelAssignment(
                                            modelType = ModelType.LIVE_VOICE,
                                            liveVoiceProviderId = otherDefaultId,
                                        ),
                                    ),
                                )
                        },
                    clearDefaultModel = clearDefaultModelUseCase,
                )

            coordinator.onDeleteLiveVoiceProviderAsset(
                scope = this,
                id = providerId,
                assignmentsUseCases = assignmentsUseCases,
            )
            advanceUntilIdle()

            assertTrue(clearDefaultModelUseCase.calls.isEmpty())
            assertEquals(listOf(providerId), deleteLiveVoiceProviderUseCase.calls)
        }

    @Test
    @Tag("characterization")
    fun `fetch filters LiveVoice models and passes selectedModelId unfiltered`() =
        runTest {
            val google = ApiProvider.GOOGLE.toAssignmentUi()
            val state =
                MutableStateFlow(
                    LiveVoiceProvidersTransientState(
                        assetDraft = LiveVoiceProviderAssetUi(provider = google, modelName = "custom-model", credentialAlias = "alias"),
                    ),
                )
            apiProviderUseCases.discoverApiModels.result =
                ApiModelDiscoveryResult(
                    models =
                        listOf(
                            DiscoveredApiModel(id = "gemini-live-1"),
                            DiscoveredApiModel(id = "gemini-pro"),
                            DiscoveredApiModel(id = "audio-model", isAudioGenerationCapable = true),
                        ),
                    scope = ApiModelDiscoveryScope(provider = ApiProvider.GOOGLE, baseUrl = "", credentialAlias = "alias"),
                )

            coordinator.onFetchLiveVoiceModels(this, state, MutableStateFlow("api-key"))
            advanceUntilIdle()

            assertEquals(listOf("gemini-live-1", "audio-model"), state.value.discoveredApiModels.map { it.id })
            assertFalse(state.value.isDiscoveringApiModels)
            val request = apiProviderUseCases.discoverApiModels.calls.single()
            assertEquals(ApiModelDiscoveryRequest(ApiProvider.GOOGLE, "api-key", "alias", null, "custom-model"), request)
        }

    @Test
    @Tag("characterization")
    fun `select clears api key and reusable credential then fetches with asset alias`() =
        runTest {
            val google = ApiProvider.GOOGLE.toAssignmentUi()
            val state =
                MutableStateFlow(
                    LiveVoiceProvidersTransientState(
                        selectedReusableApiCredentialAlias = "reuse",
                        selectedReusableApiCredentialName = "Reuse",
                        discoveredApiModels = listOf(DiscoveredApiModel(id = "old")),
                        discoveredApiModelScope = ApiModelDiscoveryScope(ApiProvider.OPENAI, "", null),
                    ),
                )
            val currentApiKey = MutableStateFlow("secret")
            val asset = LiveVoiceProviderAssetUi(id = "lv-9", provider = google, credentialAlias = "alias9")

            coordinator.onSelectLiveVoiceProviderAsset(this, state, currentApiKey, asset)
            advanceUntilIdle()

            assertEquals(asset, state.value.selectedAsset)
            assertEquals(asset, state.value.assetDraft)
            assertEquals("", currentApiKey.value)
            assertNull(state.value.selectedReusableApiCredentialAlias)
            assertNull(state.value.selectedReusableApiCredentialName)
            val request = apiProviderUseCases.discoverApiModels.calls.single()
            assertEquals(ApiProvider.GOOGLE, request.provider)
            assertEquals("", request.currentApiKey)
            assertEquals("alias9", request.credentialAlias)
            assertEquals(null, request.selectedModelId)
        }

    @Test
    @Tag("characterization")
    fun `fieldChange marking saved asset default sets default without refetch`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            val google = ApiProvider.GOOGLE.toAssignmentUi()
            val state =
                MutableStateFlow(LiveVoiceProvidersTransientState(assetDraft = LiveVoiceProviderAssetUi(id = "lv-9", provider = google)))
            val asset = LiveVoiceProviderAssetUi(id = "lv-9", provider = google, useAsDefault = true)

            coordinator.onLiveVoiceAssetFieldChange(this, state, MutableStateFlow("k"), assignments, asset)
            advanceUntilIdle()

            assertEquals(
                ModelType.LIVE_VOICE,
                assignments.setDefaultModel.calls
                    .single()
                    .modelType,
            )
            assertEquals(
                com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                    .LiveVoice(LiveVoiceProviderId("lv-9")),
                assignments.setDefaultModel.calls
                    .single()
                    .target,
            )
            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
        }

    @Test
    @Tag("characterization")
    fun `fieldChange unmarking saved default clears default`() =
        runTest {
            val clearDefault = FakeClearDefaultModelUseCase()
            val assignments = FakeSettingsAssignmentUseCases(clearDefaultModel = clearDefault)
            val google = ApiProvider.GOOGLE.toAssignmentUi()
            val state =
                MutableStateFlow(
                    LiveVoiceProvidersTransientState(
                        assetDraft = LiveVoiceProviderAssetUi(id = "lv-9", provider = google, useAsDefault = true),
                    ),
                )
            val asset = LiveVoiceProviderAssetUi(id = "lv-9", provider = google, useAsDefault = false)

            coordinator.onLiveVoiceAssetFieldChange(this, state, MutableStateFlow("k"), assignments, asset)
            advanceUntilIdle()

            assertEquals(listOf(ModelType.LIVE_VOICE), clearDefault.calls)
            assertTrue(assignments.setDefaultModel.calls.isEmpty())
        }

    @Test
    @Tag("characterization")
    fun `fieldChange provider change clears reusable credential and refetches, blank fetch is no-op`() =
        runTest {
            val google = ApiProvider.GOOGLE.toAssignmentUi()
            val idle = MutableStateFlow(LiveVoiceProvidersTransientState(assetDraft = LiveVoiceProviderAssetUi(provider = google)))
            coordinator.onFetchLiveVoiceModels(this, idle, MutableStateFlow(""))
            advanceUntilIdle()
            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())

            val state =
                MutableStateFlow(
                    LiveVoiceProvidersTransientState(
                        assetDraft = LiveVoiceProviderAssetUi(provider = google),
                        selectedReusableApiCredentialAlias = "reuse",
                        selectedReusableApiCredentialName = "Reuse",
                        discoveredApiModels = listOf(DiscoveredApiModel(id = "old")),
                    ),
                )
            val asset = LiveVoiceProviderAssetUi(provider = ApiProvider.OPENAI.toAssignmentUi())

            coordinator.onLiveVoiceAssetFieldChange(this, state, MutableStateFlow("k"), FakeSettingsAssignmentUseCases(), asset)
            advanceUntilIdle()

            assertNull(state.value.selectedReusableApiCredentialAlias)
            assertNull(state.value.selectedReusableApiCredentialName)
            assertEquals(
                ApiProvider.OPENAI,
                apiProviderUseCases.discoverApiModels.calls
                    .single()
                    .provider,
            )
        }

    @Test
    @Tag("characterization")
    fun `save success with blank key reuses credential, sets default from returned id, resets state`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            val google = ApiProvider.GOOGLE.toAssignmentUi()
            val draft =
                LiveVoiceProviderAssetUi(
                    displayName = "D",
                    provider = google,
                    voiceName = "v",
                    credentialAlias = "alias1",
                    useAsDefault = true,
                )
            val state = MutableStateFlow(LiveVoiceProvidersTransientState(assetDraft = draft, selectedReusableApiCredentialAlias = "reuse"))
            val currentApiKey = MutableStateFlow("")
            var succeeded = false

            coordinator.onSaveLiveVoiceProvider(this, state, currentApiKey, assignments) { succeeded = true }
            advanceUntilIdle()

            assertEquals(
                "reuse",
                liveVoiceUseCases.saveLiveVoiceProvider.calls
                    .single()
                    .sourceCredentialAlias,
            )
            assertEquals(
                "",
                liveVoiceUseCases.saveLiveVoiceProvider.calls
                    .single()
                    .apiKey,
            )
            assertEquals(
                com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                    .LiveVoice(LiveVoiceProviderId("lv-1")),
                assignments.setDefaultModel.calls
                    .single()
                    .target,
            )
            assertEquals(LiveVoiceProvidersTransientState(), state.value)
            assertTrue(succeeded)
        }

    @Test
    @Tag("characterization")
    fun `save with typed key ignores reusable credential alias`() =
        runTest {
            val google = ApiProvider.GOOGLE.toAssignmentUi()
            val draft = LiveVoiceProviderAssetUi(provider = google, credentialAlias = "alias1")
            val state = MutableStateFlow(LiveVoiceProvidersTransientState(assetDraft = draft, selectedReusableApiCredentialAlias = "reuse"))
            coordinator.onSaveLiveVoiceProvider(this, state, MutableStateFlow("typed"), FakeSettingsAssignmentUseCases()) {}
            advanceUntilIdle()

            assertNull(
                liveVoiceUseCases.saveLiveVoiceProvider.calls
                    .single()
                    .sourceCredentialAlias,
            )
            assertEquals(
                "typed",
                liveVoiceUseCases.saveLiveVoiceProvider.calls
                    .single()
                    .apiKey,
            )
        }

    @Test
    @Tag("characterization")
    fun `save failure retains draft, skips onSuccess and routes error`() =
        runTest {
            liveVoiceUseCases.saveLiveVoiceProvider.result = Result.failure(IllegalStateException("boom"))
            val draft = LiveVoiceProviderAssetUi(provider = ApiProvider.GOOGLE.toAssignmentUi())
            val state = MutableStateFlow(LiveVoiceProvidersTransientState(assetDraft = draft))
            var succeeded = false
            // Production scope is viewModelScope (supervisor): the save failure throws into the
            // launch CoroutineExceptionHandler instead of being caught into state.
            val scope = CoroutineScope(coroutineContext + SupervisorJob())

            coordinator.onSaveLiveVoiceProvider(scope, state, MutableStateFlow("k"), FakeSettingsAssignmentUseCases()) { succeeded = true }
            advanceUntilIdle()

            assertEquals(draft, state.value.assetDraft)
            assertFalse(succeeded)
            assertTrue(errorHandler.handledOperationNames.contains("settings.providers.liveVoice.save"))
            val request = errorHandler.handledRequests.single { it.operationName == "settings.providers.liveVoice.save" }
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to save Live Voice provider", request.devMessage)
        }

    @Test
    @Tag("characterization")
    fun `saveLiveVoiceDraft maps draft fields and returns typed saved id`() =
        runTest {
            val google = ApiProvider.GOOGLE.toAssignmentUi()
            val asset =
                LiveVoiceProviderAssetUi(
                    id = "lv-9",
                    displayName = "D",
                    provider = google,
                    voiceName = "v",
                    modelName = "m",
                    baseUrl = "https://example.invalid",
                    credentialAlias = "alias1",
                )

            val savedId = saveLiveVoiceDraft(liveVoiceUseCases, asset, apiKey = "typed", sourceCredentialAlias = "reuse")

            assertEquals(LiveVoiceProviderId("lv-1"), savedId)
            val draft = liveVoiceUseCases.saveLiveVoiceProvider.calls.single()
            assertEquals(LiveVoiceProviderId("lv-9"), draft.id)
            assertEquals("D", draft.displayName)
            assertEquals(ApiProvider.GOOGLE, draft.provider)
            assertEquals("m", draft.modelName)
            assertEquals("v", draft.voiceName)
            assertEquals("https://example.invalid", draft.baseUrl)
            assertEquals("alias1", draft.credentialAlias)
            assertEquals("typed", draft.apiKey)
            assertEquals("reuse", draft.sourceCredentialAlias)
        }

    @Test
    @Tag("characterization")
    fun `deleteLiveVoiceProviderWithDefaultClearing clears default slot before provider delete`() =
        runTest {
            val providerId = LiveVoiceProviderId("live-voice-1")
            val operationOrder = mutableListOf<String>()
            val clearDefaultModelUseCase = FakeClearDefaultModelUseCase()
            val deleteLiveVoiceProviderUseCase = liveVoiceUseCases.deleteLiveVoiceProvider
            val assignmentsUseCases =
                FakeSettingsAssignmentUseCases(
                    getDefaultModels =
                        FakeGetDefaultModelsUseCase().apply {
                            flow =
                                flowOf(listOf(DefaultModelAssignment(modelType = ModelType.LIVE_VOICE, liveVoiceProviderId = providerId)))
                        },
                    clearDefaultModel = clearDefaultModelUseCase,
                )
            clearDefaultModelUseCase.onInvoke = { operationOrder.add("clearDefault") }
            deleteLiveVoiceProviderUseCase.onInvoke = { operationOrder.add("deleteProvider") }

            deleteLiveVoiceProviderWithDefaultClearing(liveVoiceUseCases, assignmentsUseCases, providerId)

            assertEquals(listOf("clearDefault", "deleteProvider"), operationOrder)
            assertEquals(listOf(ModelType.LIVE_VOICE), clearDefaultModelUseCase.calls)
            assertEquals(listOf(providerId), deleteLiveVoiceProviderUseCase.calls)
        }
}
