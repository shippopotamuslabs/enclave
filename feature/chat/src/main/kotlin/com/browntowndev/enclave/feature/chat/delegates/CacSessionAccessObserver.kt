package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.decisionTrace
import com.browntowndev.enclave.application.telemetry.emitDecisionTraceSafely
import com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import com.browntowndev.enclave.feature.chat.CacChangesSheetUiState
import com.browntowndev.enclave.feature.chat.CacPrSheetUiState
import com.browntowndev.enclave.feature.chat.CacStepsSheetUiState
import com.browntowndev.enclave.feature.chat.toUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Coordinator-owned callbacks the observer needs without holding the coordinator. */
internal class CacSessionObserverHooks(
    val telemetry: Telemetry,
    val publishBinding: (CacChatBinding?) -> Unit,
    val onChatSwitchReset: (String?) -> Unit,
    val checkPendingEnvironmentApproval: () -> Unit,
    val cancelChooserJobs: () -> Unit,
)

internal fun stateForAccess(
    state: CacSessionUiState,
    access: CacAccessUi,
    visibleBanner: CacSessionBannerUi?,
    isPendingStop: Boolean,
): CacSessionUiState =
    state.copy(
        access = access,
        banner = visibleBanner,
        isPendingStop = isPendingStop && visibleBanner != null,
        chooser = if (access == CacAccessUi.Live) state.chooser else null,
        pendingStartConfirm = if (access == CacAccessUi.Live) state.pendingStartConfirm else null,
        pendingEnvironmentApproval =
            if (access == CacAccessUi.Live) state.pendingEnvironmentApproval else null,
        pendingPaywall = access == CacAccessUi.Paywall && state.pendingPaywall,
        // Sheets keep their copies (ENC-1427): hosting gates on Live access,
        // so rows and visibility resync with the pill when access returns.
    )

/**
 * Long-lived observation owned by [CacSessionCoordinator]: entitlement
 * access gating and per-chat binding observation with chat-switch reset.
 * Banner derivation and polling stay with the coordinator behind
 * [CacSessionObserverHooks]; shared banner state lives in
 * [CacSessionSharedState]. The idle-check on chat open is silent and
 * best-effort (ENC-389).
 */
internal class CacSessionAccessObserver(
    private val uiState: MutableStateFlow<CacSessionUiState>,
    private val shared: CacSessionSharedState,
    private val observeCacBindingUseCase: ObserveCacBindingUseCase,
    private val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
    private val stopIdleCacSessionsUseCase: StopIdleCacSessionsUseCase,
    private val hooks: CacSessionObserverHooks,
) {
    fun observeEntitlementAccess(scope: CoroutineScope) {
        observeEntitlementStateUseCase()
            .onEach { entitlement ->
                // ENC-1354: one SURFACE_OBSERVED trace per entitlement observation.
                hooks.telemetry.emitDecisionTraceSafely(
                    decisionTrace(
                        point = DecisionTracePoint.SURFACE_OBSERVED,
                        surface = DecisionSurface.SESSION_COORDINATOR,
                        entitlementStateKind = entitlement.toTraceKind(),
                        cacAccess = entitlement.toCacAccess(),
                    ),
                )
                applyEntitlementAccess(entitlement.toCacAccess().toUi())
            }
            .launchIn(scope)
    }

    fun applyEntitlementAccess(access: CacAccessUi) {
        val returningToLive =
            access == CacAccessUi.Live && uiState.value.access != CacAccessUi.Live
        val visibleBanner = shared.lastDerivedBanner.takeIf { access == CacAccessUi.Live }
        if (access != CacAccessUi.Live) hooks.cancelChooserJobs()
        uiState.update { state ->
            stateForAccess(
                state = state,
                access = access,
                visibleBanner = visibleBanner,
                isPendingStop = shared.lastBinding?.pendingStop == true,
            )
        }
        if (returningToLive && shared.lastDerivedBanner?.phase == CacSessionPhaseUi.COMPLETE) {
            hooks.checkPendingEnvironmentApproval()
        }
    }

    fun observeChatBindings(
        scope: CoroutineScope,
        chatIdState: StateFlow<String?>,
    ) {
        chatIdState
            .onEach { chatId ->
                resetForChatSwitch(scope, chatId)
            }.flatMapLatest { chatId ->
                if (chatId == null) flowOf(null) else observeCacBindingUseCase(chatId)
            }.onEach { binding -> hooks.publishBinding(binding) }
            .launchIn(scope)
    }

    fun resetForChatSwitch(
        scope: CoroutineScope,
        chatId: String?,
    ) {
        hooks.onChatSwitchReset(chatId)
        shared.derivation = CacBannerDerivation()
        shared.lastBinding = null
        shared.lastDerivedBanner = null
        shared.startJob?.cancel()
        shared.startJob = null
        hooks.cancelChooserJobs()
        shared.lastBannerPhase = null
        uiState.update {
            it.copy(
                banner = null,
                chooser = null,
                pendingStartConfirm = null,
                pendingEnvironmentApproval = null,
                stepsSheet = CacStepsSheetUiState(),
                changesSheet = CacChangesSheetUiState(),
                prSheet = CacPrSheetUiState(),
                isStarting = false,
                isPendingStop = false,
            )
        }
        if (chatId != null) launchIdleChatCheck(scope, chatId)
    }

    private fun launchIdleChatCheck(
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
}
