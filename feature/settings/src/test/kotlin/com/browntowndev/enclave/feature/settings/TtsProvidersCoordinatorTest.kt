package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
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
class TtsProvidersCoordinatorTest {
    private val apiProviderUseCases = FakeSettingsApiProviderUseCases()
    private val ttsUseCases = FakeSettingsTtsUseCases()
    private val errorHandler = FakeViewModelErrorHandler()

    private lateinit var coordinator: TtsProvidersCoordinator

    @BeforeEach
    fun setup() {
        coordinator =
            TtsProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                ttsUseCases = ttsUseCases,
                errorHandler = errorHandler,
            )
    }

    @Test
    fun `onShowTtsProvidersSheet updates sheet visibility`() =
        runTest {
            val ttsState = MutableStateFlow(TtsProvidersTransientState())

            coordinator.onShowTtsProvidersSheet(ttsState, show = true)

            assertTrue(ttsState.value.isSheetOpen)
        }

    @Test
    fun `onStartCreateTtsProviderAsset seeds google draft`() =
        runTest {
            val ttsState = MutableStateFlow(TtsProvidersTransientState())

            coordinator.onStartCreateTtsProviderAsset(ttsState)

            assertEquals(ApiProvider.GOOGLE.toAssignmentUi(), ttsState.value.assetDraft?.provider)
        }

    @Test
    fun `onSelectTtsProviderAsset clears api key`() =
        runTest {
            val ttsState = MutableStateFlow(TtsProvidersTransientState())
            val currentApiKey = MutableStateFlow("secret")
            val asset = TtsProviderAssetUi(provider = ApiProvider.GOOGLE.toAssignmentUi())

            coordinator.onSelectTtsProviderAsset(this, ttsState, currentApiKey, asset)

            assertEquals(asset, ttsState.value.selectedAsset)
            assertEquals("", currentApiKey.value)
        }

    @Test
    fun `onFetchTtsModels for FAL yields no TTS candidates after fal TTS deletion`() =
        runTest {
            val ttsState =
                MutableStateFlow(
                    TtsProvidersTransientState(
                        assetDraft =
                            TtsProviderAssetUi(
                                provider = ApiProvider.FAL.toAssignmentUi(),
                                modelName = "fal-ai/elevenlabs/tts/turbo-v2.5",
                                credentialAlias = "alias",
                            ),
                    ),
                )
            val currentApiKey = MutableStateFlow("api-key")

            val discoveredModels =
                listOf(
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "fal-ai/stable-audio",
                        isAudioGenerationCapable = true,
                    ),
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "fal-ai/elevenlabs/tts/turbo-v2.5",
                        isAudioGenerationCapable = true,
                    ),
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "fal-ai/minimax/speech-02-hd",
                        isAudioGenerationCapable = true,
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

            coordinator.onFetchTtsModels(
                scope = this,
                ttsState = ttsState,
                currentApiKey = currentApiKey,
            )

            // Let coroutine finish executing
            advanceUntilIdle()

            // ENC-1168: fal has no TTS candidates after direct fal TTS
            // deletion, so discovery yields an empty model list.
            val resultModels = ttsState.value.discoveredApiModels
            assertEquals(0, resultModels.size)
            assertEquals(
                listOf(
                    com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest(
                        provider = ApiProvider.FAL,
                        currentApiKey = "api-key",
                        credentialAlias = "alias",
                        baseUrl = null,
                        selectedModelId = null,
                    ),
                ),
                apiProviderUseCases.discoverApiModels.calls,
            )
        }

    @Test
    fun `onFetchTtsModels for Google filters out non-TTS models and preserves selectedModelId`() =
        runTest {
            val ttsState =
                MutableStateFlow(
                    TtsProvidersTransientState(
                        assetDraft =
                            TtsProviderAssetUi(
                                provider = ApiProvider.GOOGLE.toAssignmentUi(),
                                modelName = "gemini-1.5-flash-tts",
                                credentialAlias = "alias",
                            ),
                    ),
                )
            val currentApiKey = MutableStateFlow("api-key")

            val discoveredModels =
                listOf(
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "gemini-1.5-flash-tts",
                    ),
                    com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel(
                        id = "gemini-1.5-pro",
                    ),
                )

            val mockScope =
                com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope(
                    provider = ApiProvider.GOOGLE,
                    baseUrl = "",
                    credentialAlias = "alias",
                )

            apiProviderUseCases.discoverApiModels.result =
                com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult(
                    models = discoveredModels,
                    scope = mockScope,
                )

            coordinator.onFetchTtsModels(
                scope = this,
                ttsState = ttsState,
                currentApiKey = currentApiKey,
            )

            // Let coroutine finish executing
            advanceUntilIdle()

            // Verify only TTS candidate model remains
            val resultModels = ttsState.value.discoveredApiModels
            assertEquals(1, resultModels.size)
            assertEquals("gemini-1.5-flash-tts", resultModels.single().id)

            // Verify selectedModelId was passed because it is a valid Google TTS candidate
            assertEquals(
                listOf(
                    com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest(
                        provider = ApiProvider.GOOGLE,
                        currentApiKey = "api-key",
                        credentialAlias = "alias",
                        baseUrl = null,
                        selectedModelId = "gemini-1.5-flash-tts",
                    ),
                ),
                apiProviderUseCases.discoverApiModels.calls,
            )
        }

    @Test
    fun `onFetchTtsModels failure emits bounded expected outcome with provider code`() =
        runTest {
            apiProviderUseCases.discoverApiModels.failure = ProvidedInferenceException.Upstream(500, "x")
            val telemetryPort = FakeTelemetry()
            val appScope = TestScope()
            val realCoordinator =
                TtsProvidersCoordinator(
                    apiProviderUseCases = apiProviderUseCases,
                    ttsUseCases = ttsUseCases,
                    errorHandler =
                        com.browntowndev.enclave.core.ui.error.ViewModelErrorHandlerImpl(
                            loggingPort = FakeLoggingPort(),
                            crashBoundary = com.browntowndev.enclave.core.testing.FakeCrashBoundary(),
                            clock = SystemClock(),
                            operationOutcomeEmitter = OperationOutcomeEmitter(telemetry = telemetryPort, clock = SystemClock(), loggingPort = FakeLoggingPort()),
                            applicationScope = appScope,
                        ),
                )
            val ttsState =
                MutableStateFlow(
                    TtsProvidersTransientState(
                        assetDraft = TtsProviderAssetUi(provider = ApiProvider.GOOGLE.toAssignmentUi(), credentialAlias = "alias"),
                    ),
                )

            realCoordinator.onFetchTtsModels(this, ttsState, MutableStateFlow("api-key"))
            advanceUntilIdle()
            appScope.advanceUntilIdle()

            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("settings.providers.tts.models.fetch", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
            assertFalse(ttsState.value.isDiscoveringApiModels)
        }

    @Test
    fun `onFetchTtsModels cancellation emits no outcome and clears discovering`() =
        runTest {
            apiProviderUseCases.discoverApiModels.failure = CancellationException("cancelled")
            val ttsState =
                MutableStateFlow(
                    TtsProvidersTransientState(
                        assetDraft = TtsProviderAssetUi(provider = ApiProvider.GOOGLE.toAssignmentUi(), credentialAlias = "alias"),
                    ),
                )

            coordinator.onFetchTtsModels(this, ttsState, MutableStateFlow("api-key"))
            advanceUntilIdle()

            assertTrue(errorHandler.handledRequests.isEmpty())
            assertFalse(ttsState.value.isDiscoveringApiModels)
        }

    @Test
    @Tag("characterization")
    fun `fieldChange marking saved asset default sets default without refetch`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            val google = ApiProvider.GOOGLE.toAssignmentUi()
            val state = MutableStateFlow(TtsProvidersTransientState(assetDraft = TtsProviderAssetUi(id = "tts-9", provider = google)))
            val asset = TtsProviderAssetUi(id = "tts-9", provider = google, useAsDefault = true)
            coordinator.onTtsAssetFieldChange(this, state, MutableStateFlow("k"), assignments, asset)
            advanceUntilIdle()
            assertEquals(
                com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                    .Tts(TtsProviderId("tts-9")),
                assignments.setDefaultModel.calls
                    .single()
                    .target,
            )
            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
        }

    @Test
    @Tag("characterization")
    fun `fieldChange provider change clears reusable credential and refetches, blank fetch is no-op`() =
        runTest {
            val google = ApiProvider.GOOGLE.toAssignmentUi()
            val idle = MutableStateFlow(TtsProvidersTransientState(assetDraft = TtsProviderAssetUi(provider = google)))
            coordinator.onFetchTtsModels(this, idle, MutableStateFlow(""))
            advanceUntilIdle()
            assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
            val state =
                MutableStateFlow(
                    TtsProvidersTransientState(
                        assetDraft = TtsProviderAssetUi(provider = google),
                        selectedReusableApiCredentialAlias = "reuse",
                        selectedReusableApiCredentialName = "Reuse",
                        discoveredApiModels =
                            listOf(
                                com.browntowndev.enclave.domain.model.inference
                                    .DiscoveredApiModel(id = "old"),
                            ),
                    ),
                )
            val asset = TtsProviderAssetUi(provider = ApiProvider.OPENAI.toAssignmentUi())
            coordinator.onTtsAssetFieldChange(this, state, MutableStateFlow("k"), FakeSettingsAssignmentUseCases(), asset)
            advanceUntilIdle()
            assertNull(state.value.selectedReusableApiCredentialAlias)
            assertEquals(
                ApiProvider.OPENAI,
                apiProviderUseCases.discoverApiModels.calls
                    .single()
                    .provider,
            )
        }

    @Test
    @Tag("characterization")
    fun `save success sets default from returned id, resets state and calls onSuccess`() =
        runTest {
            val assignments = FakeSettingsAssignmentUseCases()
            val draft =
                TtsProviderAssetUi(
                    displayName = "D",
                    provider = ApiProvider.GOOGLE.toAssignmentUi(),
                    voiceName = "v",
                    credentialAlias = "alias1",
                    useAsDefault = true,
                )
            val state = MutableStateFlow(TtsProvidersTransientState(assetDraft = draft, selectedReusableApiCredentialAlias = "reuse"))
            var succeeded = false
            coordinator.onSaveTtsProvider(this, state, MutableStateFlow(""), assignments) { succeeded = true }
            advanceUntilIdle()
            assertEquals(
                "reuse",
                ttsUseCases.saveTtsProvider.calls
                    .single()
                    .sourceCredentialAlias,
            )
            assertEquals(
                com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                    .Tts(TtsProviderId("tts-1")),
                assignments.setDefaultModel.calls
                    .single()
                    .target,
            )
            assertEquals(TtsProvidersTransientState(), state.value)
            assertTrue(succeeded)
        }

    @Test
    @Tag("characterization")
    fun `save failure retains draft, skips onSuccess, routes error, delete forwards id`() =
        runTest {
            ttsUseCases.saveTtsProvider.result = Result.failure(IllegalStateException("boom"))
            val draft = TtsProviderAssetUi(provider = ApiProvider.GOOGLE.toAssignmentUi())
            val state = MutableStateFlow(TtsProvidersTransientState(assetDraft = draft))
            var succeeded = false
            // Production scope is viewModelScope (supervisor): the save failure throws into the
            // launch CoroutineExceptionHandler instead of being caught into state.
            val scope = CoroutineScope(coroutineContext + SupervisorJob())
            coordinator.onSaveTtsProvider(scope, state, MutableStateFlow("k"), FakeSettingsAssignmentUseCases()) { succeeded = true }
            advanceUntilIdle()
            assertEquals(draft, state.value.assetDraft)
            assertFalse(succeeded)
            assertTrue(errorHandler.handledOperationNames.contains("settings.providers.tts.save"))
            val request = errorHandler.handledRequests.single { it.operationName == "settings.providers.tts.save" }
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to save TTS provider", request.devMessage)
            coordinator.onDeleteTtsProviderAsset(this, TtsProviderId("tts-7"))
            advanceUntilIdle()
            assertEquals(listOf(TtsProviderId("tts-7")), ttsUseCases.deleteTtsProvider.calls)
        }
}
