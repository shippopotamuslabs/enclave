package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacEffectiveEndpointPort
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult

/**
 * In-memory [CacEffectiveEndpointPort] fake: tests set [endpointUrl] to
 * the URL the effective endpoint should resolve to (a normalized daemon
 * URL, or a gateway URL to model ENC-1030 gateway mode), or leave it
 * null to model nothing configured. [endpointError] makes the throwing
 * variant fail (e.g. [CacRemoteException.InvalidUrl] for an invalid
 * configured daemon URL); the OrNull variant then returns null, like
 * the production resolver.
 */
class FakeCacEffectiveEndpointPort(
    var endpointUrl: String? = null,
    var endpointError: CacRemoteException? = null,
    var reachableOverride: Boolean? = null,
) : CacEffectiveEndpointPort {
    override suspend fun effectiveEndpointUrl(): String {
        endpointError?.let { throw it }
        return endpointUrl ?: throw CacRemoteException.NotConfigured
    }

    override suspend fun isEndpointReachable(): Boolean = reachableOverride ?: (endpointUrl != null && endpointError == null)

    override suspend fun effectiveEndpointUrlOrNull(): String? =
        if (endpointError != null) null else endpointUrl

    /** Optional explicit probe result (ENC-1354); null derives from the fields above. */
    var probeResultOverride: EndpointProbeResult? = null

    override suspend fun probeEndpoint(): EndpointProbeResult {
        probeResultOverride?.let { return it }
        reachableOverride?.let { return if (it) EndpointProbeResult.REACHABLE_LIVE else EndpointProbeResult.UNREACHABLE_LIVE }
        return if (endpointUrl != null && endpointError == null) {
            EndpointProbeResult.REACHABLE_LIVE
        } else {
            EndpointProbeResult.NO_ENDPOINT
        }
    }
}
