package com.browntowndev.enclave.domain.model.config

/**
 * One row of the Provided roster (ENC-1042).
 *
 * The roster itself has no hard-coded copy in code: it arrives from
 * Remote Config (`provided_models_json`) through
 * `ProvidedCatalogPort`. This type is only the typed row shape.
 * The shipped Remote Config defaults XML in `:core:infrastructure:data`
 * is the only bundled roster copy.
 */
data class ProvidedRosterModel(
    val modelId: String,
    val displayName: String,
    /** Mirrors the roster `capabilities.vision` flag. */
    val isMultimodal: Boolean,
    /** Mirrors the roster `contextLength` value. */
    val contextLength: Int,
    /** Mirrors the roster `pricing.promptUsdPerMillion` value. */
    val promptUsdPerMillion: Double,
    /** Mirrors the roster `pricing.completionUsdPerMillion` value. */
    val completionUsdPerMillion: Double,
    /** Mirrors the roster `capabilities.reasoning` flag. */
    val supportsReasoning: Boolean,
)

/**
 * One atomic snapshot of the Provided roster plus its default-enabled
 * set (ENC-1042). The single [ProvidedRosterSnapshot] replaces two
 * separate flows so readers never observe a roster paired with a
 * stale default-enabled set.
 */
data class ProvidedRosterSnapshot(
    val roster: List<ProvidedRosterModel> = emptyList(),
    val defaultEnabledModelIds: Set<String> = emptySet(),
)
