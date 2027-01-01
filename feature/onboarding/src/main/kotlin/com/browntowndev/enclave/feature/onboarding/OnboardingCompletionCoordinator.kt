package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.onboarding.BulkAssignApiProviderUseCase
import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SkipOnboardingOptionalSetupUseCase
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.SeedEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SetModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.TtsProviderDraft
import com.browntowndev.enclave.core.ui.component.assignment.toApiPresetDraft
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import com.browntowndev.enclave.domain.model.config.SeedEnabledModelsOutcome
import com.browntowndev.enclave.domain.model.config.SetEnabledModelOutcome
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.TtsProviderPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Upper bound for the post-seed defaults wait in
 * [OnboardingCompletionCoordinator]. The Room defaults flow re-queries on
 * collection, so the seeded row normally appears immediately; the bound only
 * stops completion from hanging if the emission never arrives.
 */
internal const val PROVIDED_DEFAULT_VISIBILITY_TIMEOUT_MILLIS = 5_000L

/**
 * Attempts per completion for the Provided default seed (ENC-1043):
 * one initial attempt plus one re-pick when assignment rejects the
 * pick because a fresh catalog landed between pick and assignment.
 */
internal const val PROVIDED_PICK_ATTEMPTS = 2

/**
 * Completion step for onboarding: age and terms, API assignment, deferred TTS
 * and media saves, then the navigate-to-chat event. Extracted from
 * [OnboardingViewModel] so that class stays under the LargeClass threshold.
 */
// ENC-1438 (LongParameterList): constructor takes the onboarding state flow, event channel, and scope plus confirm-age, automatic-error-tracking, complete-onboarding, bulk-assign, TTS/default-model, flow-mode, roster/seed, and entitlement use cases; each is a distinct port wired at the ViewModel provision site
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
    private val getDefaultModelsUseCase: GetDefaultModelsUseCase,
    private val resolveOnboardingFlowModeUseCase: ResolveOnboardingFlowModeUseCase,
    private val skipOnboardingOptionalSetup: SkipOnboardingOptionalSetupUseCase,
    private val mediaCoordinator: OnboardingMediaCoordinator,
    private val observeProvidedRoster: ObserveProvidedRosterUseCase,
    private val seedEnabledModels: SeedEnabledModelsUseCase,
    private val observeEnabledModels: ObserveEnabledModelsUseCase,
    private val setModelEnabled: SetModelEnabledUseCase,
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
                devMessage = "onboarding_provider_assign_failed",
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
        val deps =
            ProvidedSeedAttemptDeps(
                seedEnabledModels = seedEnabledModels,
                observeEnabledModels = observeEnabledModels,
                setModelEnabled = setModelEnabled,
                setDefaultModelUseCase = setDefaultModelUseCase,
                reportFailure = { cause ->
                    reportFailure(
                        operationName = "onboarding.provided.seedDefault",
                        userMessage = "Failed to set up Enclave Cloud",
                        cause = cause,
                        devMessage = "onboarding_provided_seed_default_failed",
                    )
                },
                awaitSeededVisible = { catalogId -> awaitSeededProvidedDefaultVisible(catalogId) },
            )
        var result: Boolean? = null
        var lastInvalidAssignment: SetDefaultModelOutcome.InvalidAssignment? = null
        repeat(PROVIDED_PICK_ATTEMPTS) { attempt ->
            if (result != null) return@repeat
            // Re-read snapshot per attempt (ENC-1043 R3): SetDefault re-reads
            // current() at assign time, so a fresh catalog can reject the pick.
            val snapshot = observeProvidedRoster.current()
            when (
                val attemptOutcome =
                    attemptProvidedSeed(snapshot, attempt, lastInvalidAssignment, deps)
            ) {
                ProvidedSeedAttemptOutcome.Success -> result = true
                ProvidedSeedAttemptOutcome.EmptyRosterFirstAttempt -> return true
                ProvidedSeedAttemptOutcome.Failed -> result = false
                is ProvidedSeedAttemptOutcome.Retryable ->
                    lastInvalidAssignment = attemptOutcome.invalidAssignment
            }
        }
        return result ?: false
    }

    /**
     * Waits until a fresh defaults collection (started after the seed write
     * returned, so its first Room emission already reflects the write)
     * shows the seeded Provided assignment on the DEFAULT slot. Completion must
     * not send NavigateToChat before that reading exists: navigate handling
     * reads the provided-default flag at navigate time, and sending first
     * can route an entitled first-run user to MODEL_DOWNLOAD. On timeout
     * the wait gives up and completion proceeds rather than hanging on
     * [OnboardingUiState.isSaving] forever.
     */
    private suspend fun awaitSeededProvidedDefaultVisible(catalogId: String) {
        withTimeoutOrNull(PROVIDED_DEFAULT_VISIBILITY_TIMEOUT_MILLIS) {
            getDefaultModelsUseCase().first { assignments ->
                assignments.any { assignment ->
                    assignment.modelType == ModelType.DEFAULT &&
                        assignment.source == ModelSource.PROVIDED &&
                        assignment.providedModelId == catalogId
                }
            }
        }
        currentCoroutineContext().ensureActive()
    }

    private suspend fun saveDeferredTtsIfConfigured(latestState: OnboardingUiState): Boolean {
        if (!latestState.isTtsConfigured) {
            return true
        }
        // Save deferred TTS provider if configured
        val draft = latestState.ttsProviderAssetDraft
        val ttsDraft =
            TtsProviderDraft(
                id =
                    com.browntowndev.enclave.domain.model.config
                        .TtsProviderId(draft.id),
                displayName = draft.displayName,
                provider = draft.provider.toDomain(),
                voiceName = draft.voiceName,
                modelName = ttsModelNameForDraft(draft),
                baseUrl = draft.baseUrl,
                credentialAlias =
                    draft.credentialAlias.takeIf { it.isNotBlank() }
                        ?: draft.provider
                            .toDomain()
                            .name
                            .lowercase(),
                apiKey = latestState.ttsApiKey,
                sourceCredentialAlias = null,
            )
        val result = saveTtsProviderUseCase(ttsDraft)
        if (result.isFailure) {
            reportFailure(
                operationName = "onboarding.tts.save",
                userMessage = "Failed to save TTS provider",
                cause = result.exceptionOrNull(),
                devMessage = "onboarding_tts_save_failed",
            )
            return false
        }
        // Honor the form's Use as Default toggle, mirroring Settings.
        if (draft.useAsDefault) {
            val outcome =
                setDefaultModelUseCase(
                    modelType = ModelType.TTS,
                    target =
                        com.browntowndev.enclave.domain.model.config.DefaultModelTarget
                            .Tts(result.getOrThrow()),
                )
            val failure = outcome.failureOrNull()
            if (failure != null) {
                reportFailure(
                    operationName = "onboarding.tts.setDefault",
                    userMessage = "Failed to set default TTS provider",
                    cause = failure,
                    devMessage = "onboarding_tts_set_default_failed",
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
                devMessage = "onboarding_media_save_failed",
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
                errorHandler.handleOnboardingFailure(
                    operationName = "onboarding.optionalSetup.skip",
                    userMessage = "",
                    cause = e,
                    devMessage = "onboarding_optional_setup_skip_failed",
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
        devMessage: String,
    ) {
        errorHandler.handleOnboardingFailure(
            operationName = operationName,
            userMessage = userMessage,
            cause = cause,
            devMessage = devMessage,
        )
        uiState.update {
            it.copy(
                isSaving = false,
                saveError = userMessage,
            )
        }
    }
}

/** Dependencies for one Provided-seed attempt (ENC-1043 R4 extraction). */
private class ProvidedSeedAttemptDeps(
    val seedEnabledModels: SeedEnabledModelsUseCase,
    val observeEnabledModels: ObserveEnabledModelsUseCase,
    val setModelEnabled: SetModelEnabledUseCase,
    val setDefaultModelUseCase: SetDefaultModelUseCase,
    val reportFailure: (Throwable?) -> Unit,
    val awaitSeededVisible: suspend (String) -> Unit,
)

private sealed interface ProvidedSeedAttemptOutcome {
    data object Success : ProvidedSeedAttemptOutcome

    data object EmptyRosterFirstAttempt : ProvidedSeedAttemptOutcome

    data object Failed : ProvidedSeedAttemptOutcome

    data class Retryable(
        val invalidAssignment: SetDefaultModelOutcome.InvalidAssignment,
    ) : ProvidedSeedAttemptOutcome
}

/**
 * One Provided-seed attempt (ENC-1043 R3/R4). Picks the first
 * default-enabled roster entry, else the first entry (ENC-1042).
 * Seeds ids intersected with the merged roster plus the pick before
 * assigning (ENC-1043 R2/R3). An empty roster on a retry reports the
 * original rejection instead of masking it as success; on the first
 * attempt it keeps the empty-roster success. DataStore-backed calls
 * that throw report through [ProvidedSeedAttemptDeps.reportFailure]
 * instead of crashing completion.
 */
private suspend fun attemptProvidedSeed(
    snapshot: ProvidedRosterSnapshot,
    attempt: Int,
    lastInvalidAssignment: SetDefaultModelOutcome.InvalidAssignment?,
    deps: ProvidedSeedAttemptDeps,
): ProvidedSeedAttemptOutcome {
    val initialPick = initialProvidedPick(snapshot)
    if (initialPick == null) {
        if (lastInvalidAssignment == null) {
            return ProvidedSeedAttemptOutcome.EmptyRosterFirstAttempt
        }
        deps.reportFailure(lastInvalidAssignment.failureOrNull())
        return ProvidedSeedAttemptOutcome.Failed
    }
    val rosterIds = snapshot.roster.map { it.modelId }.toSet()
    val seedIds = (snapshot.defaultEnabledModelIds intersect rosterIds) + initialPick.modelId
    try {
        val seedOutcome = deps.seedEnabledModels(seedIds)
        val pick =
            if (seedOutcome == SeedEnabledModelsOutcome.AlreadySeeded) {
                pickFromSeededAllowlist(
                    deps.observeEnabledModels,
                    deps.setModelEnabled,
                    snapshot,
                    initialPick,
                )
            } else {
                initialPick
            }
        val outcome =
            pick?.let { catalogModel ->
                deps.setDefaultModelUseCase(
                    modelType = ModelType.DEFAULT,
                    target = DefaultModelTarget.Provided(catalogModel.modelId),
                )
            }
        return when {
            outcome == SetDefaultModelOutcome.Success && pick != null -> {
                deps.awaitSeededVisible(pick.modelId)
                ProvidedSeedAttemptOutcome.Success
            }
            outcome is SetDefaultModelOutcome.InvalidAssignment &&
                attempt < PROVIDED_PICK_ATTEMPTS - 1 ->
                ProvidedSeedAttemptOutcome.Retryable(outcome)
            else -> {
                deps.reportFailure(
                    outcome?.failureOrNull()
                        ?: IllegalStateException("Provided default model could not be enabled"),
                )
                ProvidedSeedAttemptOutcome.Failed
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        deps.reportFailure(error)
        return ProvidedSeedAttemptOutcome.Failed
    }
}

/**
 * The initial Provided pick for a snapshot: the first default-enabled
 * roster entry, else the first roster entry, else null.
 */
private fun initialProvidedPick(snapshot: ProvidedRosterSnapshot): ProvidedRosterModel? =
    snapshot.roster.firstOrNull { it.modelId in snapshot.defaultEnabledModelIds }
        ?: snapshot.roster.firstOrNull()

/**
 * Picks the Provided default when the allowlist was already seeded
 * (ENC-1043 R3): seeding no-ops in that state, so the initial pick
 * may sit outside the seeded allowlist and SetDefault would reject
 * it on every retry. Prefer the first default-enabled roster entry
 * inside the seeded intersection, else the first roster entry
 * there. When the intersection is empty, explicitly enable the
 * fallback pick. Safe on this path only: completion runs once for
 * a first-run FULL-flow user before any settings toggle exists, so
 * enabling the single model being assigned cannot resurrect a
 * model the user deliberately disabled (no such toggle has run).
 * Returns null when the enable does not apply.
 */
private suspend fun pickFromSeededAllowlist(
    observeEnabledModels: ObserveEnabledModelsUseCase,
    setModelEnabled: SetModelEnabledUseCase,
    snapshot: ProvidedRosterSnapshot,
    fallbackPick: ProvidedRosterModel,
): ProvidedRosterModel? {
    val seededIds = observeEnabledModels().first().enabledModelIds
    val inIntersection = snapshot.roster.filter { it.modelId in seededIds }
    if (inIntersection.isNotEmpty()) {
        return inIntersection.firstOrNull { it.modelId in snapshot.defaultEnabledModelIds }
            ?: inIntersection.first()
    }
    val enableOutcome =
        setModelEnabled(
            modelId = fallbackPick.modelId,
            enabled = true,
        )
    return if (enableOutcome == SetEnabledModelOutcome.Updated) {
        fallbackPick
    } else {
        null
    }
}

private fun ttsModelNameForDraft(draft: com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi): String? =
    draft.modelName?.takeIf { it.isNotBlank() }
        ?: if (TtsProviderPolicy.supportsModelDiscovery(draft.provider.toDomain())) {
            TtsProviderPolicy.defaultModelId(draft.provider.toDomain())
        } else {
            null
        }
