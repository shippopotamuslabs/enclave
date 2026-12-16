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
import com.browntowndev.enclave.core.ui.component.byok.defaultTtsModelId
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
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

            if (latestState.selectedModelChoice == ModelChoice.API) {
                if (!latestState.hasSelectedProvider) {
                    uiState.update { it.copy(isSaving = false, saveError = "No provider selected") }
                    return@launch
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
                    return@launch
                }
            }

            // Save deferred TTS provider if configured
            if (latestState.isTtsConfigured) {
                val draft = latestState.ttsProviderAssetDraft
                val ttsDraft =
                    TtsProviderDraft(
                        id = com.browntowndev.enclave.domain.model.config.TtsProviderId(draft.id),
                        displayName = draft.displayName,
                        provider = draft.provider.toDomain(),
                        voiceName = draft.voiceName,
                        modelName =
                            draft.modelName?.takeIf { it.isNotBlank() }
                                ?: if (
                                    draft.provider.toDomain() == ApiProvider.GOOGLE ||
                                    draft.provider.toDomain() == ApiProvider.FAL
                                ) {
                                    defaultTtsModelId(draft.provider.toDomain())
                                } else {
                                    null
                                },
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
                    return@launch
                }
                // Honor the form's Use as Default toggle, mirroring Settings.
                if (draft.useAsDefault) {
                    val outcome =
                        setDefaultModelUseCase(
                            modelType = ModelType.TTS,
                            localConfigId = null,
                            apiConfigId = null,
                            ttsProviderId = result.getOrThrow(),
                        )
                    val failure = outcome.failureOrNull()
                    if (failure != null) {
                        reportFailure(
                            operationName = "onboarding.tts.setDefault",
                            userMessage = "Failed to set default TTS provider",
                            cause = failure,
                        )
                        return@launch
                    }
                }
            }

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
                return@launch
            }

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

            completeOnboarding()
            uiState.update { it.copy(isSaving = false, saveError = null) }
            events.send(OnboardingEvent.NavigateToChat)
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
