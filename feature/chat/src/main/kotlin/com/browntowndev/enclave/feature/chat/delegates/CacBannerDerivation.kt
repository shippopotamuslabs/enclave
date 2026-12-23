package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi

/**
 * Sticky-banner derivation state (ENC-384 review): terminal phases survive
 * the lifecycle layer's DONE/FAILED -> STOPPED recording sequence, and a
 * dismissed terminal banner stays dismissed for that session until a new
 * binding arrives. Held by the coordinator; the derivation itself is the
 * pure [deriveCacBanner] function below so the rules are unit-testable
 * without driving flows.
 */
internal data class CacBannerDerivation(
    val stickyTerminal: CacSessionBannerUi? = null,
    val stickySessionId: String? = null,
    val dismissedKey: String? = null,
    val wasActive: Boolean = false,
)

/** Dismissal key for a banner of [phase] belonging to [sessionId]. */
internal fun cacBannerKey(
    sessionId: String,
    phase: CacSessionPhaseUi,
): String = sessionId + ":" + phase.name

private val RUNNING_STATUSES =
    setOf(CacSessionStatus.RUNNING, CacSessionStatus.IDLE, CacSessionStatus.WAITING)

/**
 * Derives the banner to show for [binding] given [previous] derivation
 * state, returning the banner and the next state. Pure: no side effects,
 * computed by the caller before any state update.
 *
 * Rules: provisioning shows STARTING, running/idle/waiting RUNNING, and
 * UNKNOWN its own phase (never asserted running). DONE/FAILED become
 * sticky terminal banners that survive a later STOPPED binding for the
 * same session. A tombstoned (pending-stop) binding shows the sticky
 * terminal banner if any, otherwise STOPPED derived from the binding
 * itself, so the session never silently disappears while its deferred
 * stop is outstanding. A dismissed banner (matching dismissal key) stays
 * hidden across re-emissions, including the DONE -> STOPPED transition.
 */
internal fun deriveCacBanner(
    binding: CacChatBinding?,
    previous: CacBannerDerivation,
): Pair<CacSessionBannerUi?, CacBannerDerivation> {
    if (binding == null) return null to CacBannerDerivation()
    val sticky = previous.stickyTerminal.takeIf { previous.stickySessionId == binding.sessionId }
    return when {
        binding.pendingStop -> derivePendingStopBanner(binding, previous, sticky)
        binding.status == CacSessionStatus.PROVISIONING ->
            bannerFor(binding, CacSessionPhaseUi.STARTING) to previous.copy(wasActive = true)
        binding.status in RUNNING_STATUSES ->
            bannerFor(binding, CacSessionPhaseUi.RUNNING) to previous.copy(wasActive = true)
        binding.status == CacSessionStatus.UNKNOWN ->
            bannerFor(binding, CacSessionPhaseUi.UNKNOWN) to previous.copy(wasActive = true)
        binding.status == CacSessionStatus.DONE ->
            terminalBannerFor(binding, previous, CacSessionPhaseUi.COMPLETE)
        binding.status == CacSessionStatus.FAILED ->
            terminalBannerFor(binding, previous, CacSessionPhaseUi.FAILED)
        else -> deriveStoppedBanner(binding, previous, sticky)
    }
}

private fun bannerFor(
    binding: CacChatBinding,
    phase: CacSessionPhaseUi,
): CacSessionBannerUi =
    CacSessionBannerUi(phase = phase, environment = binding.environment, project = binding.project)

private fun derivePendingStopBanner(
    binding: CacChatBinding,
    previous: CacBannerDerivation,
    sticky: CacSessionBannerUi?,
): Pair<CacSessionBannerUi?, CacBannerDerivation> {
    val candidate = sticky ?: bannerFor(binding, CacSessionPhaseUi.STOPPED)
    return visibleBannerFor(previous, binding.sessionId, candidate) to
        previous.copy(stickyTerminal = candidate, stickySessionId = binding.sessionId)
}

private fun terminalBannerFor(
    binding: CacChatBinding,
    previous: CacBannerDerivation,
    phase: CacSessionPhaseUi,
): Pair<CacSessionBannerUi?, CacBannerDerivation> {
    val candidate = bannerFor(binding, phase)
    return visibleBannerFor(previous, binding.sessionId, candidate) to
        previous.copy(stickyTerminal = candidate, stickySessionId = binding.sessionId, wasActive = false)
}

private fun deriveStoppedBanner(
    binding: CacChatBinding,
    previous: CacBannerDerivation,
    sticky: CacSessionBannerUi?,
): Pair<CacSessionBannerUi?, CacBannerDerivation> {
    // STOPPED: keep the sticky terminal banner when there is one;
    // otherwise surface STOPPED only if this session was seen active.
    val candidate = sticky ?: if (previous.wasActive) bannerFor(binding, CacSessionPhaseUi.STOPPED) else null
    if (candidate == null) return null to previous
    return visibleBannerFor(previous, binding.sessionId, candidate) to
        previous.copy(stickyTerminal = candidate, stickySessionId = binding.sessionId)
}

private fun visibleBannerFor(
    previous: CacBannerDerivation,
    sessionId: String,
    candidate: CacSessionBannerUi,
): CacSessionBannerUi? =
    if (previous.dismissedKey == cacBannerKey(sessionId, candidate.phase)) null else candidate
