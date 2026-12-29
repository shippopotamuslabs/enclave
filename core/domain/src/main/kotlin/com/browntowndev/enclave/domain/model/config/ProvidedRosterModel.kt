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
    /** Provider endpoints from the merged live catalog (ENC-1082). */
    val endpoints: List<OpenRouterModelEndpoint> = emptyList(),
    /** True when the model has endpoint data and every endpoint has a known down status (status < 0). */
    val allProvidersDown: Boolean = false,
    /**
     * True when every live endpoint requires data collection, so the
     * model only serves under `data_collection: allow` (ENC-1306). The
     * catalog pipeline computes this per build; old catalog blobs
     * without the field read as false.
     */
    val requiresDataCollection: Boolean = false,
)

