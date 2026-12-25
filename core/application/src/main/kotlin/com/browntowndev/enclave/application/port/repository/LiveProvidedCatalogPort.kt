package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.flow.StateFlow

/**
 * Source of the live merged Provided catalog fetched through the cloud proxy
 * (ENC-1043, ENC-1081, ENC-1082): the full OpenRouter model list + endpoints
 * the `providedLiveCatalog` function returns. The client never calls a
 * provider API directly and never holds a provider key.
 *
 * [state] explicitly distinguishes loading, signed-out, loaded (with
 * optional server `builtAtMillis`), and classified failure. A failed refresh
 * after a successful fetch keeps the prior [ProvidedCatalogLoadState.Loaded]
 * state. Never throws (cancellation aside).
 */
interface LiveProvidedCatalogPort {
    /** Explicit load state of the live catalog. */
    val state: StateFlow<ProvidedCatalogLoadState>

    /** The latest successfully fetched live catalog, in server order. */
    val catalog: StateFlow<List<ProvidedRosterModel>>

    /**
     * Fetches the live catalog through the proxy and replaces [state] /
     * [catalog] on success. When [forceRefresh] is true, sends
     * `{"refresh":true}` so the server checks its freshness floor before
     * triggering a single-flight rebuild.
     *
     * Returns whether the fetch succeeded (ENC-1075 R2-7). A failed fetch
     * after a successful one keeps the prior [ProvidedCatalogLoadState.Loaded]
     * state but returns false, so a caller that forced the refresh can
     * surface the failure while background callers stay silent. A call
     * coalesced onto an in-flight fetch returns that fetch's outcome; a
     * non-forced call skipped by the cooldown returns whether the current
     * state is Loaded. Cancellation still throws.
     */
    suspend fun refresh(forceRefresh: Boolean = false): Boolean

    /**
     * Drops the fetched catalog on sign-out or account deletion and
     * transitions [state] to [ProvidedCatalogLoadState.SignedOut].
     */
    suspend fun clear()
}
