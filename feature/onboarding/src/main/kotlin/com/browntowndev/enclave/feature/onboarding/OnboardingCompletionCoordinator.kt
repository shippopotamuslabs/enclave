package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.onboarding.CompleteOnboardingUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ConfirmAgeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.ResolveOnboardingFlowModeUseCase
import com.browntowndev.enclave.application.usecase.onboarding.SetAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.SeedEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SetModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.TtsProviderDraft
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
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
 * collection, so the seeded row normally appears immediately. On timeout
 * completion fails in place (ENC-1455): nothing persists and no
 * NavigateToChat fires, so the "start chatting" promise cannot land the
 * user on the model-download screen instead.
 */
internal const val PROVIDED_DEFAULT_VISIBILITY_TIMEOUT_MILLIS = 5_000L

/** Save error shown when the bounded Provided-default visibility wait times out (ENC-1455). */
internal const val PROVIDED_VISIBILITY_TIMEOUT_MESSAGE = "Failed to set up Enclave Cloud. Tap Retry."

/** Save error shown when completion throws outside a handled step (ENC-1455 E1). */
internal const val COMPLETION_FAILURE_MESSAGE = "Failed to set up Enclave Cloud. Tap Retry."

/**
 * Attempts per completion for the Provided default seed (ENC-1043):
 * one initial attempt plus one re-pick when assignment rejects the
 * pick because a fresh catalog landed between pick and assignment.
 */
internal const val PROVIDED_PICK_ATTEMPTS = 2

/**
 * Visibility wait owed a retry after a timeout (ENC-1455): the seed
 * write already succeeded, so retry re-runs only this wait for the
 * recorded pick — never the age/terms saves or a duplicate seed.
 * RESTORED has no seed write; its retry waits for the synced
 * Provided assignment on the same defaults flow. A second timeout
 * clears the pending wait so the next tap re-runs the full
 * pick/seed path instead of waiting on a stale catalog id.
 * [matches] is the one canonical visibility predicate per variant;
 * RestoredProvided mirrors the startup gate in
 * MainStartupCoordinator (any PROVIDED assignment).
 */
private sealed interface PendingVisibility {
    fun matches(assignments: List<DefaultModelAssignment>): Boolean

    data class Seeded(val catalogId: String) : PendingVisibility {
        override fun matches(assignments: List<DefaultModelAssignment>): Boolean =
            assignments.any { assignment ->
                assignment.modelType == ModelType.DEFAULT &&
                    assignment.source == ModelSource.PROVIDED &&
                    assignment.providedModelId == catalogId
            }
    }

    data object RestoredProvided : PendingVisibility {
        override fun matches(assignments: List<DefaultModelAssignment>): Boolean =
            assignments.any { it.source == ModelSource.PROVIDED }
    }
}

/**
 * Completion step for onboarding: age and terms, the Enclave Cloud
 * Provided default seed, deferred TTS and media saves, then the
 * navigate-to-chat event. Extracted from
 * [OnboardingViewModel] so that class stays under the LargeClass threshold.
 */
// ENC-1438 (LongParameterList): constructor takes the onboarding state flow, event channel, and scope plus confirm-age, automatic-error-tracking, complete-onboarding, TTS/default-model, flow-mode, roster/seed, and entitlement use cases; each is a distinct port wired at the ViewModel provision site. ENC-1455 (TooManyFunctions): completion owns the visibility/retry/deferred-save steps in one stateful pending-wait flow; splitting the coordinator would scatter that state across collaborators.
@Suppress("LongParameterList", "TooManyFunctions")
internal class OnboardingCompletionCoordinator(
    private val uiState: MutableStateFlow<OnboardingUiState>,
    private val events: Channel<OnboardingEvent>,
    private val scope: CoroutineScope,
    private val confirmAge: ConfirmAgeUseCase,
    private val setAutomaticErrorTracking: SetAutomaticErrorTrackingUseCase,
    private val completeOnboarding: CompleteOnboardingUseCase,
    private val saveTtsProviderUseCase: SaveTtsProviderUseCase,
    private val setDefaultModelUseCase: SetDefaultModelUseCase,
    private val getDefaultModelsUseCase: GetDefaultModelsUseCase,
    private val resolveOnboardingFlowModeUseCase: ResolveOnboardingFlowModeUseCase,
    private val mediaCoordinator: OnboardingMediaCoordinator,
    private val observeProvidedRoster: ObserveProvidedRosterUseCase,
    private val seedEnabledModels: SeedEnabledModelsUseCase,
    private val observeEnabledModels: ObserveEnabledModelsUseCase,
    private val setModelEnabled: SetModelEnabledUseCase,
    private val errorHandler: ViewModelErrorHandler,
    private val currentPlanUi: () -> OnboardingPlanUi = { OnboardingPlanUi.UNKNOWN },
) {
    private var pendingVisibility: PendingVisibility? = null

    fun complete() {
        val state = uiState.value
        // Duplicate-tap guard (ENC-1452): a running completion owns
        // isSaving from entry (set synchronously below, before the
        // launch and its refresh), so a second tap cannot race a
        // second save. Error returns inside the launch clear it.
        if (state.isSaving) return
        if (!state.ageConfirmed) {
            uiState.update { it.copy(saveError = "Age confirmation is required") }
            return
        }
        if (!state.tosAccepted) {
            uiState.update { it.copy(saveError = "Terms of Service agreement is required") }
            return
        }
        uiState.update { it.copy(isSaving = true, saveError = null) }

        scope.launch { runCompletion(state) }
    }

    private suspend fun runCompletion(state: OnboardingUiState) {
        try {
            val latestState = resolveVisibility(state) ?: return
            // Retry (ENC-1455): re-apply the tracking toggle from the
            // latest state before deferred saves; age was saved on the
            // first attempt and is not re-saved.
            if (pendingVisibility != null) {
                setAutomaticErrorTracking(latestState.automaticErrorTrackingEnabled)
            }
            if (!saveDeferredSteps(latestState)) return
            // Re-check entitlement immediately before persist: a
            // revocation during the visibility wait fails closed here.
            if (!requireEntitledForFull(uiState.value)) return
            pendingVisibility = null
            completeOnboarding()
            uiState.update { it.copy(isSaving = false, saveError = null) }
            events.send(OnboardingEvent.NavigateToChat)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportFailure(
                operationName = "onboarding.completion",
                userMessage = COMPLETION_FAILURE_MESSAGE,
                cause = e,
                devMessage = "onboarding_completion_failed",
            )
        }
    }

    /**
     * Resolves the Provided-default visibility requirement for this
     * attempt, or null when the attempt already failed in place (the
     * failure surface is set by the reporting step). Retry re-runs
     * only the recorded wait; fresh attempts run refresh, the
     * entitled guard, age/terms saves, then [ensureProvidedVisibility].
     */
    private suspend fun resolveVisibility(state: OnboardingUiState): OnboardingUiState? {
        pendingVisibility?.let { pending ->
            return if (retryPendingVisibility(pending)) uiState.value else null
        }
        if (state.flowMode == OnboardingFlowModeUi.FULL) {
            refreshFlowMode()
        }
        val latestState = uiState.value
        if (!requireEntitledForFull(latestState)) return null

        confirmAge()
        setAutomaticErrorTracking(latestState.automaticErrorTrackingEnabled)

        return if (ensureProvidedVisibility(latestState)) latestState else null
    }

    /**
     * Hard guard (ENC-1451): a FULL-flow completion requires an entitled
     * reading at save time. Runs before the age/terms saves, at seed
     * time, and again immediately before persist, so a revocation
     * landing during the visibility wait fails closed in place
     * instead of persisting onboardingCompleted. RESTORED is exempt.
     */
    private fun requireEntitledForFull(latestState: OnboardingUiState): Boolean {
        if (latestState.flowMode == OnboardingFlowModeUi.FULL &&
            currentPlanUi() != OnboardingPlanUi.ENTITLED
        ) {
            uiState.update {
                it.copy(isSaving = false, saveError = "Enclave Cloud subscription required")
            }
            return false
        }
        return true
    }

    private suspend fun retryPendingVisibility(pending: PendingVisibility): Boolean {
        if (!requireEntitledForFull(uiState.value)) return false
        if (awaitProvidedVisible(pending::matches)) return true
        // Second timeout: drop the recorded wait so the next tap
        // re-runs the full pick/seed path instead of waiting forever
        // on a stale catalog id. Success leaves the pending wait in
        // place until the deferred saves succeed (runCompletion).
        pendingVisibility = null
        reportVisibilityTimeout(pending, recordPending = false)
        return false
    }

    private fun reportVisibilityTimeout(
        pending: PendingVisibility,
        recordPending: Boolean = true,
    ) {
        if (recordPending) pendingVisibility = pending
        val (operationName, detail) =
            when (pending) {
                is PendingVisibility.Seeded ->
                    "onboarding.provided.visibilityTimeout" to
                        "Seeded Provided default ${pending.catalogId} did not become visible " +
                        "within ${PROVIDED_DEFAULT_VISIBILITY_TIMEOUT_MILLIS}ms"
                PendingVisibility.RestoredProvided ->
                    "onboarding.provided.restoredVisibilityTimeout" to
                        "Synced Provided default did not become visible " +
                        "within ${PROVIDED_DEFAULT_VISIBILITY_TIMEOUT_MILLIS}ms"
            }
        reportFailure(
            operationName = operationName,
            userMessage = PROVIDED_VISIBILITY_TIMEOUT_MESSAGE,
            cause = NoSuchElementException(detail),
            devMessage = "onboarding_provided_seed_visibility_timeout",
        )
    }

    private suspend fun saveDeferredSteps(latestState: OnboardingUiState): Boolean {
        if (!saveDeferredTtsIfConfigured(latestState)) return false
        return saveDeferredMediaConfigured(latestState)
    }

    /**
     * Guarantees a visible Provided default before completion persists
     * (ENC-1455). FULL seeds the Enclave Cloud default assignment
     * (ENC-588): entitled users get the first catalog model on the
     * default chat slot instead of a model-choice step. RESTORED never
     * seeds; it waits on the same defaults flow for the synced
     * Provided assignment the startup gate reads.
     */
    private suspend fun ensureProvidedVisibility(latestState: OnboardingUiState): Boolean {
        if (latestState.flowMode == OnboardingFlowModeUi.RESTORED) {
            if (awaitProvidedVisible(PendingVisibility.RestoredProvided::matches)) return true
            reportVisibilityTimeout(PendingVisibility.RestoredProvided)
            return false
        }
        if (!requireEntitledForFull(latestState)) return false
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
                awaitSeededVisible = { catalogId ->
                    awaitProvidedVisible(PendingVisibility.Seeded(catalogId)::matches)
                },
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
                is ProvidedSeedAttemptOutcome.VisibilityTimedOut -> {
                    reportVisibilityTimeout(PendingVisibility.Seeded(attemptOutcome.catalogId))
                    result = false
                }
                ProvidedSeedAttemptOutcome.Failed -> result = false
                is ProvidedSeedAttemptOutcome.Retryable ->
                    lastInvalidAssignment = attemptOutcome.invalidAssignment
            }
        }
        return result ?: false
    }

    /**
     * Bounded wait on a fresh defaults collection for [matches].
     * Completion must not send NavigateToChat before the reading
     * exists: navigate handling reads the provided-default flag at
     * navigate time, and sending first can route an entitled user to
     * MODEL_DOWNLOAD. Returns false on timeout; the caller surfaces
     * the failure and records the wait for a wait-only retry
     * (ENC-1455). The seeded FULL wait starts after the seed write
     * returned, so its first Room emission already reflects the
     * write; the RESTORED wait matches any synced Provided slot,
     * mirroring the startup gate predicate.
     */
    private suspend fun awaitProvidedVisible(
        matches: (List<DefaultModelAssignment>) -> Boolean,
    ): Boolean {
        val visible =
            withTimeoutOrNull(PROVIDED_DEFAULT_VISIBILITY_TIMEOUT_MILLIS) {
                getDefaultModelsUseCase().first(matches)
            }
        currentCoroutineContext().ensureActive()
        return visible != null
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

    internal suspend fun refreshFlowMode() {
        // Freeze pre-check (ENC-1452): past step 0 the mode cannot
        // change, so skip the resolver (and its verdict wait) entirely.
        // The in-update check below still covers a step advance that
        // raced the suspending resolution.
        if (uiState.value.currentStep > 0) return
        val flowMode = resolveOnboardingFlowModeUseCase().toUi()
        uiState.update { state ->
            // Freeze (ENC-1452): past step 0 the resolved mode must not
            // flip in either direction, so the pager keeps its page
            // count under the current step when a late sync or verdict
            // lands mid-wizard. Every landing marks the first
            // resolution resolved (ENC-1452), which opens the welcome
            // step gate. At step 0 resolution may still settle; the
            // ENC-1451 clamp keeps RESTORED on its welcome step.
            when {
                state.currentStep > 0 -> state.copy(isFlowModeResolved = true)
                flowMode == OnboardingFlowModeUi.RESTORED ->
                    state.copy(flowMode = flowMode, currentStep = 0, isFlowModeResolved = true)
                else -> state.copy(flowMode = flowMode, isFlowModeResolved = true)
            }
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
    val awaitSeededVisible: suspend (String) -> Boolean,
)

private sealed interface ProvidedSeedAttemptOutcome {
    data object Success : ProvidedSeedAttemptOutcome

    data class VisibilityTimedOut(
        val catalogId: String,
    ) : ProvidedSeedAttemptOutcome

    data object Failed : ProvidedSeedAttemptOutcome

    data class Retryable(
        val invalidAssignment: SetDefaultModelOutcome.InvalidAssignment,
    ) : ProvidedSeedAttemptOutcome
}

/**
 * One Provided-seed attempt (ENC-1043 R3/R4). Picks the first
 * default-enabled roster entry, else the first entry (ENC-1042).
 * Seeds ids intersected with the merged roster plus the pick before
 * assigning (ENC-1043 R2/R3). An empty roster reports failure on
 * either attempt (ENC-1455: no pick means no visible Provided
 * default to guarantee); on a retry the original rejection is the
 * reported cause. DataStore-backed calls that throw report through
 * [ProvidedSeedAttemptDeps.reportFailure] instead of crashing
 * completion.
 */
private suspend fun attemptProvidedSeed(
    snapshot: ProvidedRosterSnapshot,
    attempt: Int,
    lastInvalidAssignment: SetDefaultModelOutcome.InvalidAssignment?,
    deps: ProvidedSeedAttemptDeps,
): ProvidedSeedAttemptOutcome {
    val initialPick = initialProvidedPick(snapshot)
    if (initialPick == null) {
        deps.reportFailure(
            lastInvalidAssignment?.failureOrNull()
                ?: IllegalStateException("Provided roster is empty"),
        )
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
                if (deps.awaitSeededVisible(pick.modelId)) {
                    ProvidedSeedAttemptOutcome.Success
                } else {
                    ProvidedSeedAttemptOutcome.VisibilityTimedOut(pick.modelId)
                }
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
