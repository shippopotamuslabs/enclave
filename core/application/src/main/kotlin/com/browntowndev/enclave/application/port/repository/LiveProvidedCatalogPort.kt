package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.flow.StateFlow

/**
 * Source of the live Provided catalog fetched through the cloud proxy
 * (ENC-1043): the full OpenRouter model list the `providedLiveCatalog`
 * function returns for the signed-in user's provisioned key. The
 * client never calls a provider API directly and never holds a
 * provider key; authentication and entitlement are enforced
 * server-side.
 *
 * [catalog] stays empty until the first successful fetch. Consumers
 * treat an empty catalog as "no live data yet" and fall back to the
 * Remote Config roster from [ProvidedCatalogPort]; a failed refresh
 * keeps the prior catalog and never throws (cancellation aside), so
 * signed-out users and offline runs keep the fallback roster.
 * No Firebase or HTTP types appear in this contract.
 */
interface LiveProvidedCatalogPort {
    /** The latest successfully fetched live catalog, in server order. */
    val catalog: StateFlow<List<ProvidedRosterModel>>

    /**
     * Fetches the live catalog through the proxy and replaces
     * [catalog] on success. Any failure (signed out, endpoint not
     * configured, HTTP error, malformed payload) keeps the prior
     * catalog. Concurrent calls share one in-flight fetch in the
     * production implementation.
     */
    suspend fun refresh()

    /**
     * Drops the fetched catalog (account teardown on sign-out or
     * account deletion, ENC-1043 R1): consumers fall back to the
     * Remote Config roster until the next successful fetch.
     */
    suspend fun clear()
}
