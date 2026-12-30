package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

/**
 * Persisted state of the provided-media (live Fal catalog) enabled-models
 * allowlist (ENC-1158).
 *
 * Separate DataStore set mirroring [ByokEnabledModelsState]: unseeded means
 * every provided media model in the current Fal catalog is enabled. The first
 * toggle seeds from the caller-supplied visible catalog ids in one atomic
 * write; once seeded, membership is authoritative, including an explicitly
 * empty set. Ids are Fal catalog model ids (e.g. `fal-ai/flux/schnell`).
 */
data class ProvidedMediaEnabledModelsState(
    val enabledModelIds: Set<String> = emptySet(),
    val isSeeded: Boolean = false,
    val disabledModelIds: Set<String> = emptySet(),
) {
    init {
        require(enabledModelIds.all { it.isNotEmpty() && it == it.trim() }) {
            "enabledModelIds must contain only non-blank, trimmed model ids"
        }
        require(disabledModelIds.all { it.isNotEmpty() && it == it.trim() }) {
            "disabledModelIds must contain only non-blank, trimmed model ids"
        }
        require(!isSeeded || disabledModelIds.isEmpty()) {
            "disabledModelIds must be empty when isSeeded is true"
        }
    }

    /** Returns the authoritative allowlist when seeded, or [fallbackModelIds] minus [disabledModelIds] otherwise. */
    fun effectiveEnabledIds(fallbackModelIds: Set<String> = emptySet()): Set<String> =
        if (isSeeded) enabledModelIds else fallbackModelIds - disabledModelIds

    /** Returns true when [modelId] is enabled under the current seeded/fallback rules. */
    fun isEnabled(
        modelId: String,
        fallbackModelIds: Set<String> = emptySet(),
    ): Boolean {
        val normalized = modelId.trim()
        if (normalized.isEmpty()) return false
        return if (isSeeded) {
            normalized in enabledModelIds
        } else {
            normalized in fallbackModelIds && normalized !in disabledModelIds
        }
    }

    /**
     * Returns an updated state with [modelId] enabled or disabled using the
     * seeded allowlist contract.
     */
    fun withModelEnabled(
        modelId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String> = emptySet(),
    ): ProvidedMediaEnabledModelsState {
        require(modelId.isNotEmpty() && modelId == modelId.trim()) {
            "modelId must be non-blank and trimmed"
        }
        val baseIds =
            if (isSeeded) {
                enabledModelIds
            } else {
                enabledModelIds + ProvidedMediaEnabledModelsPolicy.normalizeIds(unseededBaselineIds) - disabledModelIds
            }
        val updated = if (enabled) baseIds + modelId else baseIds - modelId
        return ProvidedMediaEnabledModelsState(
            enabledModelIds = updated,
            isSeeded = true,
            disabledModelIds = emptySet(),
        )
    }

    /**
     * Records an explicit per-model override without flipping [isSeeded], so
     * partial trending pages never hide unseen models.
     */
    fun withModelDisabledOverride(
        modelId: String,
        disabled: Boolean,
    ): ProvidedMediaEnabledModelsState {
        require(modelId.isNotEmpty() && modelId == modelId.trim()) {
            "modelId must be non-blank and trimmed"
        }
        return if (isSeeded) {
            withModelEnabled(modelId = modelId, enabled = !disabled)
        } else {
            val updated = if (disabled) disabledModelIds + modelId else disabledModelIds - modelId
            copy(disabledModelIds = updated)
        }
    }

    companion object {
        /** Builds a validated state from raw persisted strings at the storage boundary. */
        fun fromRaw(
            rawIds: Iterable<String>,
            isSeeded: Boolean,
            rawDisabledIds: Iterable<String> = emptySet(),
        ): ProvidedMediaEnabledModelsState =
            ProvidedMediaEnabledModelsState(
                enabledModelIds = ProvidedMediaEnabledModelsPolicy.normalizeIds(rawIds),
                isSeeded = isSeeded,
                disabledModelIds =
                    if (isSeeded) emptySet() else ProvidedMediaEnabledModelsPolicy.normalizeIds(rawDisabledIds),
            )
    }
}

/** Outcome of toggling one provided media model in the allowlist. */
sealed interface SetProvidedMediaModelEnabledOutcome {
    data object Updated : SetProvidedMediaModelEnabledOutcome

    data object InvalidModelId : SetProvidedMediaModelEnabledOutcome
}

/** Pure policy helpers for the provided-media enabled-models allowlist (ENC-1158). */
object ProvidedMediaEnabledModelsPolicy {
    /** Trims entries, removes blanks, and deduplicates while preserving iteration order. */
    fun normalizeIds(ids: Iterable<String>): Set<String> = EnabledModelsPolicy.normalizeIds(ids)
}

/** Explicit load state of the live Fal media catalog (ENC-1158). */
sealed interface ProvidedMediaCatalogLoadState {
    data object Loading : ProvidedMediaCatalogLoadState

    data class Loaded(
        val models: List<DiscoveredApiModel>,
    ) : ProvidedMediaCatalogLoadState

    data object Failed : ProvidedMediaCatalogLoadState
}
