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
    val sessionId = binding.sessionId
    val sticky = previous.stickyTerminal.takeIf { previous.stickySessionId == sessionId }

    fun banner(phase: CacSessionPhaseUi) = CacSessionBannerUi(phase = phase, environment = binding.environment, project = binding.project)

    fun visible(candidate: CacSessionBannerUi): CacSessionBannerUi? =
        if (previous.dismissedKey == cacBannerKey(sessionId, candidate.phase)) null else candidate

    return when {
        binding.pendingStop -> {
            val candidate = sticky ?: banner(CacSessionPhaseUi.STOPPED)
            visible(candidate) to previous.copy(stickyTerminal = candidate, stickySessionId = sessionId)
        }
        binding.status == CacSessionStatus.PROVISIONING ->
            banner(CacSessionPhaseUi.STARTING) to previous.copy(wasActive = true)
        binding.status == CacSessionStatus.RUNNING ||
            binding.status == CacSessionStatus.IDLE ||
            binding.status == CacSessionStatus.WAITING ->
            banner(CacSessionPhaseUi.RUNNING) to previous.copy(wasActive = true)
        binding.status == CacSessionStatus.UNKNOWN ->
            banner(CacSessionPhaseUi.UNKNOWN) to previous.copy(wasActive = true)
        binding.status == CacSessionStatus.DONE -> {
            val candidate = banner(CacSessionPhaseUi.COMPLETE)
            visible(candidate) to
                previous.copy(stickyTerminal = candidate, stickySessionId = sessionId, wasActive = false)
        }
        binding.status == CacSessionStatus.FAILED -> {
            val candidate = banner(CacSessionPhaseUi.FAILED)
            visible(candidate) to
                previous.copy(stickyTerminal = candidate, stickySessionId = sessionId, wasActive = false)
        }
        else -> {
            // STOPPED: keep the sticky terminal banner when there is one;
            // otherwise surface STOPPED only if this session was seen active.
            val candidate = sticky ?: if (previous.wasActive) banner(CacSessionPhaseUi.STOPPED) else null
            if (candidate == null) {
                null to previous
            } else {
                visible(candidate) to previous.copy(stickyTerminal = candidate, stickySessionId = sessionId)
            }
        }
    }
}
