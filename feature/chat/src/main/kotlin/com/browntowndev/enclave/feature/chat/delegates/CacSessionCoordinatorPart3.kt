package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.deriveEnvironmentName
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.toEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.toUi
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import com.browntowndev.enclave.application.telemetry.emitDecisionTraceSafely
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
import java.util.UUID
import kotlinx.coroutines.launch

internal fun CacSessionChooserUiState.withEnvironments(
    result: Result<List<CacEnvironmentInfo>>,
    savedEnvironment: String,
): CacSessionChooserUiState {
    val environments = result.getOrNull()
    if (environments == null) {
        val rows = savedEnvironmentRows(savedEnvironment)
        return copy(
            isLoadingEnvironments = false,
            environments = rows,
            selectedEnvironment = rows.firstOrNull()?.name.orEmpty(),
            envLoadFailed = true,
        )
    }
    val options =
        environments.map { it.toRowUi() }.ifEmpty {
            savedEnvironmentRows(savedEnvironment)
        }
    return copy(
        isLoadingEnvironments = false,
        environments = options,
        selectedEnvironment =
            options.firstOrNull { it.name == selectedEnvironment }?.name ?: options.firstOrNull()?.name.orEmpty(),
        envLoadFailed = false,
    )
}

internal fun CacSessionCoordinator.observeEntitlementAccess(scope: CoroutineScope) {
    observeEntitlementStateUseCase()
        .onEach { entitlement ->
            // ENC-1354: one SURFACE_OBSERVED trace per entitlement observation.
            scope.launch {
                telemetry.emitDecisionTraceSafely(
                    DecisionTraceOutcome(
                        eventId = TelemetryEventId(UUID.randomUUID().toString()),
                        timestampMs = System.currentTimeMillis(),
                        point = DecisionTracePoint.SURFACE_OBSERVED,
                        surface = DecisionSurface.SESSION_COORDINATOR,
                        entitlementStateKind = entitlement.toTraceKind(),
                        cacAccess = entitlement.toCacAccess(),
                    ),
                )
            }
            applyEntitlementAccess(entitlement.toCacAccess().toUi())
        }
        .launchIn(scope)
}

internal fun CacSessionCoordinator.applyEntitlementAccess(access: CacAccessUi) {
    val returningToLive =
        access == CacAccessUi.Live && _uiState.value.access != CacAccessUi.Live
    val visibleBanner = lastDerivedBanner.takeIf { access == CacAccessUi.Live }
    if (access != CacAccessUi.Live) cancelChooserJobs()
    _uiState.update { state ->
        stateForAccess(
            state = state,
            access = access,
            visibleBanner = visibleBanner,
        )
    }
    if (returningToLive && lastDerivedBanner?.phase == CacSessionPhaseUi.COMPLETE) {
        checkPendingEnvironmentApproval()
    }
}

internal fun CacSessionCoordinator.stateForAccess(
    state: CacSessionUiState,
    access: CacAccessUi,
    visibleBanner: CacSessionBannerUi?,
): CacSessionUiState =

    state.copy(
        access = access,
        banner = visibleBanner,
        isPendingStop = lastBinding?.pendingStop == true && visibleBanner != null,
        chooser = if (access == CacAccessUi.Live) state.chooser else null,
        pendingStartConfirm = if (access == CacAccessUi.Live) state.pendingStartConfirm else null,
        pendingEnvironmentApproval =
            if (access == CacAccessUi.Live) state.pendingEnvironmentApproval else null,
        pendingPaywall = access == CacAccessUi.Paywall && state.pendingPaywall,
    )
internal fun CacSessionCoordinator.cancelChooserJobs() {
    bindJob?.cancel()
    bindJob = null
    envLoadJob?.cancel()
    envLoadJob = null
    repoLoadJob?.cancel()
    repoLoadJob = null
    repoConnectJob?.cancel()
    repoConnectJob = null
}

internal fun CacSessionCoordinator.observeChatBindings(
    scope: CoroutineScope,
    chatIdState: StateFlow<String?>,
) {
    chatIdState
        .onEach { chatId ->
            resetForChatSwitch(scope, chatId)
        }.flatMapLatest { chatId ->
            if (chatId == null) flowOf(null) else observeCacBindingUseCase(chatId)
        }.onEach { binding -> publishBanner(binding) }
        .launchIn(scope)
}

internal fun CacSessionCoordinator.resetForChatSwitch(
    scope: CoroutineScope,
    chatId: String?,
) {
    stopPollingExcept(chatId)
    derivation = CacBannerDerivation()
    lastBinding = null
    lastDerivedBanner = null
    startJob?.cancel()
    startJob = null
    cancelChooserJobs()
    lastBannerPhase = null
    _uiState.update {
        it.copy(
            banner = null,
            chooser = null,
            pendingStartConfirm = null,
            pendingEnvironmentApproval = null,
            isStarting = false,
            isPendingStop = false,
        )
    }
    if (chatId != null) launchIdleChatCheck(scope, chatId)
}

internal fun CacSessionCoordinator.launchIdleChatCheck(
    scope: CoroutineScope,
    chatId: String,
) {
    // On-chat-open idle check (ENC-389): silent and
    // best-effort; the periodic worker is the backstop.
    scope.launch {
        try {
            stopIdleCacSessionsUseCase.checkChat(chatId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DebugLog.d(
                CacSessionCoordinator.TAG,
                "CAC idle check on chat open failed (" + error.javaClass.simpleName + ")",
            )
        }
    }
}

internal fun CacSessionCoordinator.selectExistingEnvironment(
    environmentName: String,
    repo: String,
) {
    updateChooser {
        it.toBrowseStep().copy(
            selectedEnvironment = environmentName,
            project = repo,
            justAddedEnvironment = null,
        )
    }
}

internal fun CacSessionCoordinator.bindPickedRepo(
    scope: CoroutineScope,
    repo: String,
) {
    val name = deriveEnvironmentName(repo)
    bindJob?.cancel()
    updateChooser { it.withPickerBinding(CacChooserStepUi.RepoPicker.BindState.Binding) }
    bindJob =
        scope.launch {
            when (val result = bindCacEnvironmentRepoUseCase(name, repo)) {
                is CacEnvironmentResult.Success -> applyBindSuccess(repo, result.value.toEnvironmentRowUi())
                else -> applyBindFailure(repo, result)
            }
        }
}
