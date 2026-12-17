package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.CacRemoteException

/**
 * Supplies the effective CAC endpoint URL for identity comparisons
 * (ENC-1030): the user-configured daemon URL when one is set, otherwise
 * the `cacGateway` Firebase Function URL. Session bindings are pinned to
 * this value at creation, and lifecycle reattach/stop flows compare
 * against it, so gateway-mode bindings (no configured daemon URL) match
 * exactly like direct-daemon bindings.
 *
 * The URL is an identity, not a credential: resolving it never requires
 * the stored MCP password or a signed-in user. Credential resolution
 * stays in the infrastructure endpoint resolver used by the session port.
 */
interface CacEffectiveEndpointPort {
    /**
     * The effective endpoint URL.
     *
     * @throws CacRemoteException.NotConfigured when no daemon URL is
     * configured and no gateway URL can be derived.
     * @throws CacRemoteException.InvalidUrl when the configured daemon
     * URL fails validation.
     */
    suspend fun effectiveEndpointUrl(): String

    /**
     * The effective endpoint URL, or null when it cannot be resolved
     * (nothing configured, no derivable gateway URL, or an invalid
     * configured daemon URL). Never throws for configuration problems.
     */
    suspend fun effectiveEndpointUrlOrNull(): String?
}
