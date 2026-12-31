package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult

/**
 * Supplies the effective CAC endpoint URL for identity comparisons
 * (ENC-1030/ENC-1032): the `cacGateway` Firebase Function URL, or a
 * debug-build daemon override when one is present. Session bindings
 * are pinned to this value at creation, and lifecycle reattach/stop
 * flows compare against it.
 *
 * The URL is an identity, not a credential: resolving it never requires
 * a signed-in user. Credential resolution stays in the infrastructure
 * endpoint resolver used by the session port.
 */
interface CacEffectiveEndpointPort {
    /**
     * The effective endpoint URL.
     *
     * @throws CacRemoteException.NotConfigured when no gateway URL can
     * be derived and no debug override is present.
     */
    suspend fun effectiveEndpointUrl(): String

    /**
     * The effective endpoint URL, or null when it cannot be resolved
     * (no debug override and no derivable gateway URL). Never throws
     * for configuration problems.
     */
    suspend fun effectiveEndpointUrlOrNull(): String?

    /**
     * Whether the CAC daemon gateway is reachable right now (ENC-1092
     * document routing). The default keeps the pre-probe meaning —
     * reachable iff an endpoint resolves; the production implementation
     * probes the gateway and caches briefly.
     */
    suspend fun isEndpointReachable(): Boolean = effectiveEndpointUrlOrNull() != null

    /**
     * Reachability probe with live/cached distinction (ENC-1354). The
     * default derives from [isEndpointReachable] as a live answer; the
     * production implementation overrides with real cache tracking.
     * ENC-1356 production contract: successes cache briefly, failures
     * never cache; a live probe retries consecutive attempts, a recent
     * success overrides fresh failures (grace window), and only
     * exhausted retries with no recent success report
     * [EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE].
     */
    suspend fun probeEndpoint(): EndpointProbeResult {
        if (effectiveEndpointUrlOrNull() == null) return EndpointProbeResult.NO_ENDPOINT
        return if (isEndpointReachable()) EndpointProbeResult.REACHABLE_LIVE else EndpointProbeResult.UNREACHABLE_LIVE
    }
}

/** Endpoint port that never resolves; the document-routing fallback default (ENC-1092). */
object NoopCacEffectiveEndpointPort : CacEffectiveEndpointPort {
    override suspend fun effectiveEndpointUrl(): String = throw CacRemoteException.NotConfigured

    override suspend fun effectiveEndpointUrlOrNull(): String? = null

    override suspend fun probeEndpoint(): EndpointProbeResult = EndpointProbeResult.NO_ENDPOINT
}
