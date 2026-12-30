package com.browntowndev.enclave.domain.model.config

/** Classified failure cause for live Provided catalog fetches (ENC-1081). */
enum class ProvidedCatalogFailureReason {
    UNAUTHENTICATED,
    ENDPOINT_UNCONFIGURED,
    HTTP_ERROR,
    MALFORMED_PAYLOAD,
    TRANSPORT_FAILURE,
}

/** Explicit load state of the live Provided model catalog (ENC-1081). */
sealed interface ProvidedCatalogLoadState {
    data object Loading : ProvidedCatalogLoadState

    data object SignedOut : ProvidedCatalogLoadState

    data class Loaded(
        val models: List<ProvidedRosterModel>,
        val builtAtMillis: Long? = null,
        val trendingModelIds: List<String> = emptyList(),
    ) : ProvidedCatalogLoadState

    data class Failed(
        val reason: ProvidedCatalogFailureReason,
        val httpStatus: Int? = null,
    ) : ProvidedCatalogLoadState
}

/**
 * One atomic snapshot of the Provided catalog state plus its
 * default-enabled ID set (ENC-1042, ENC-1081).
 *
 * Remote Config owns only [defaultEnabledModelIds]; [roster] contains
 * models only when [catalogState] is [ProvidedCatalogLoadState.Loaded].
 */
data class ProvidedRosterSnapshot(
    val roster: List<ProvidedRosterModel> = emptyList(),
    val defaultEnabledModelIds: Set<String> = emptySet(),
    val catalogState: ProvidedCatalogLoadState = ProvidedCatalogLoadState.Loading,
)
