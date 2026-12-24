package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.onboarding.BulkAssignApiProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SkipOnboardingOptionalSetupUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.TtsProviderDraft
import com.browntowndev.enclave.core.ui.component.assignment.toApiPresetDraft
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.ProvidedModelCatalog
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.TtsProviderPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Completion step for onboarding: age and terms, API assignment, deferred TTS
 * and media saves, then the navigate-to-chat event. Extracted from
 * [OnboardingViewModel] so that class stays under the LargeClass threshold.
 */
// ENC-943 (LongParameterList, 14 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class OnboardingCompletionCoordinator(
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val events: Channel<OnboardingEvent>,
    private val scope: CoroutineScope,
    private val confirmAge: ConfirmAgeUseCase,
    private val setAutomaticErrorTracking: SetAutomaticErrorTrackingUseCase,
    private val completeOnboarding: CompleteOnboardingUseCase,
    private val bulkAssignApiProviderUseCase: BulkAssignApiProviderUseCase,
    private val saveTtsProviderUseCase: SaveTtsProviderUseCase,
    private val setDefaultModelUseCase: SetDefaultModelUseCase,
    private val resolveOnboardingFlowModeUseCase: ResolveOnboardingFlowModeUseCase,
    private val skipOnboardingOptionalSetup: SkipOnboardingOptionalSetupUseCase,
    private val mediaCoordinator: OnboardingMediaCoordinator,
    private val errorHandler: ViewModelErrorHandler,
    private val currentPlanUi: () -> OnboardingPlanUi = { OnboardingPlanUi.UNKNOWN },
) {
    fun complete() {
        val state = uiState.value
        if (!state.ageConfirmed) {
            uiState.update { it.copy(saveError = "Age confirmation is required") }
            return
        }
        if (!state.tosAccepted) {
            uiState.update { it.copy(saveError = "Terms of Service agreement is required") }
            return
        }

        scope.launch {
            if (state.flowMode == OnboardingFlowModeUi.FULL) {
                refreshFlowMode()
            }
            val latestState = uiState.value
            uiState.update { it.copy(isSaving = true, saveError = null) }

            confirmAge()
            setAutomaticErrorTracking(latestState.automaticErrorTrackingEnabled)

            if (!saveCompletionSteps(latestState)) return@launch

            skipOptionalSetupIfNeeded(latestState)

            completeOnboarding()
            uiState.update { it.copy(isSaving = false, saveError = null) }
            events.send(OnboardingEvent.NavigateToChat)
        }
    }

    private suspend fun assignSelectedProviderIfNeeded(latestState: OnboardingUiState): Boolean {
        if (latestState.selectedModelChoice != ModelChoice.API) {
            return true
        }
        if (!latestState.hasSelectedProvider) {
            uiState.update { it.copy(isSaving = false, saveError = "No provider selected") }
            return false
        }
        val provider = latestState.apiModelAssetDraft.provider.toDomain()
        val credentials =
            ApiCredentials(
                id =
                    com.browntowndev.enclave.domain.model.config
                        .ApiCredentialsId(""),
                displayName = provider.name,
                provider = provider,
                baseUrl = latestState.apiModelAssetDraft.baseUrl?.takeIf { it.isNotBlank() },
                credentialAlias = provider.name.lowercase(),
            )
        val result =
            bulkAssignApiProviderUseCase(
                credentials = credentials,
                apiKey = latestState.apiKey,
                presetDraft =
                    latestState.apiModelPresetDraft
                        .copy(
                            displayName =
                                latestState.apiModelPresetDraft.displayName
                                    .ifBlank { latestState.apiModelPresetDraft.modelId },
                        ).toApiPresetDraft(),
            )
        if (result.isFailure) {
            reportFailure(
                operationName = "onboarding.provider.assign",
                userMessage = "Failed to save provider",
                cause = result.exceptionOrNull(),
            )
            return false
        }
        return true
    }

    private suspend fun saveCompletionSteps(latestState: OnboardingUiState): Boolean {
        if (!assignSelectedProviderIfNeeded(latestState)) return false
        if (!seedProvidedDefaultIfEntitled(latestState)) return false
        if (!saveDeferredTtsIfConfigured(latestState)) return false
        if (!saveDeferredMediaConfigured(latestState)) return false
        return true
    }

    /**
     * Seeds the Enclave Cloud default assignment on completion (ENC-588):
     * entitled FULL-flow users get the first catalog model on the default
     * chat slot instead of a model-choice step. RESTORED users keep their
     * synced assignments untouched and never route through this seed.
     */
    private suspend fun seedProvidedDefaultIfEntitled(latestState: OnboardingUiState): Boolean {
        if (latestState.flowMode != OnboardingFlowModeUi.FULL) return true
        if (currentPlanUi() != OnboardingPlanUi.ENTITLED) return true
        val catalogModel = ProvidedModelCatalog.models.firstOrNull() ?: return true
        val outcome =
            setDefaultModelUseCase(
                modelType = ModelType.FAST,
                target = DefaultModelTarget.Provided(catalogModel.modelId),
            )
        val failure = outcome.failureOrNull()
        if (failure != null) {
            reportFailure(
                operationName = "onboarding.provided.seedDefault",
                userMessage = "Failed to set up Enclave Cloud",
                cause = failure,
            )
            return false
        }
        return true
    }

    private suspend fun saveDeferredTtsIfConfigured(latestState: OnboardingUiState): Boolean {
        if (!latestState.isTtsConfigured) {
            return true
        }
        // Save deferred TTS provider if configured
        val draft = latestState.ttsProviderAssetDraft
        val ttsDraft =
            TtsProviderDraft(
                id = com.browntowndev.enclave.domain.model.config.TtsProviderId(draft.id),
                displayName = draft.displayName,
                provider = draft.provider.toDomain(),
                voiceName = draft.voiceName,
                modelName = ttsModelNameForDraft(draft),
                baseUrl = draft.baseUrl,
                credentialAlias =
                    draft.credentialAlias.takeIf { it.isNotBlank() }
                        ?: draft.provider.toDomain().name.lowercase(),
                apiKey = latestState.ttsApiKey,
                sourceCredentialAlias = null,
            )
        val result = saveTtsProviderUseCase(ttsDraft)
        if (result.isFailure) {
            reportFailure(
                operationName = "onboarding.tts.save",
                userMessage = "Failed to save TTS provider",
                cause = result.exceptionOrNull(),
            )
            return false
        }
        // Honor the form's Use as Default toggle, mirroring Settings.
        if (draft.useAsDefault) {
            val outcome =
                setDefaultModelUseCase(
                    modelType = ModelType.TTS,
                    target = com.browntowndev.enclave.domain.model.config.DefaultModelTarget.Tts(result.getOrThrow()),
                )
            val failure = outcome.failureOrNull()
            if (failure != null) {
                reportFailure(
                    operationName = "onboarding.tts.setDefault",
                    userMessage = "Failed to set default TTS provider",
                    cause = failure,
                )
                return false
            }
        }
        return true
    }

    private suspend fun saveDeferredMediaConfigured(latestState: OnboardingUiState): Boolean {
        // Save deferred Media provider if configured (assigns defaults
        // when the draft asks to be used as default).
        try {
            mediaCoordinator.saveConfiguredMediaProvider(latestState)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportFailure(
                operationName = "onboarding.media.save",
                userMessage = "Failed to save media provider",
                cause = e,
            )
            return false
        }
        return true
    }

    private suspend fun skipOptionalSetupIfNeeded(latestState: OnboardingUiState) {
        if (latestState.selectedModelChoice == ModelChoice.SET_UP_LATER) {
            // Skipping is best-effort and never blocks completion: a missing
            // catalog or decision-store failure leaves stored decisions untouched.
            try {
                skipOnboardingOptionalSetup()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorHandler.handleExpected(
                    operationName = "onboarding.optionalSetup.skip",
                    userMessage = "",
                    cause = e,
                )
            }
        }
    }

    internal suspend fun refreshFlowMode() {
        val flowMode = resolveOnboardingFlowModeUseCase().toUi()
        uiState.update { state ->
            state.copy(
                flowMode = flowMode,
                selectedModelChoice =
                    when (flowMode) {
                        OnboardingFlowModeUi.RESTORED -> ModelChoice.RESTORED
                        OnboardingFlowModeUi.FULL ->
                            if (state.selectedModelChoice == ModelChoice.RESTORED) {
                                ModelChoice.UNDECIDED
                            } else {
                                state.selectedModelChoice
                            }
                    },
            )
        }
    }

    private fun reportFailure(
        operationName: String,
        userMessage: String,
        cause: Throwable?,
    ) {
        errorHandler.handleExpected(
            operationName = operationName,
            userMessage = userMessage,
            cause = cause,
        )
        uiState.update {
            it.copy(
                isSaving = false,
                saveError = userMessage,
            )
        }
    }
}

private fun ttsModelNameForDraft(
    draft: com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi,
): String? =
    draft.modelName?.takeIf { it.isNotBlank() }
        ?: if (TtsProviderPolicy.supportsModelDiscovery(draft.provider.toDomain())) {
            TtsProviderPolicy.defaultModelId(draft.provider.toDomain())
        } else {
            null
        }
