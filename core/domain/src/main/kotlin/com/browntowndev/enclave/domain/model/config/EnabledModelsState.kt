package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Persisted state of the user's Enabled Models allowlist (ENC-664).
 *
 * When [isSeeded] is false (fresh install before starter seeding or first user edit),
 * [effectiveEnabledIds] returns the caller's fallback catalog ids so pickers and
 * slot assignment keep working cleanly. Once [isSeeded] is true, [enabledModelIds]
 * is authoritative — including when the user explicitly disables every model.
 *
 * Every entry in [enabledModelIds] is guaranteed non-blank and already trimmed;
 * raw storage values enter through [fromRaw].
 */
data class EnabledModelsState(
    val enabledModelIds: Set<String> = emptySet(),
    val isSeeded: Boolean = false,
) {
    init {
        require(enabledModelIds.all { it.isNotEmpty() && it == it.trim() }) {
            "enabledModelIds must contain only non-blank, trimmed model ids"
        }
    }

    /** Returns the authoritative allowlist when seeded, or [fallbackCatalogIds] otherwise. */
    fun effectiveEnabledIds(fallbackCatalogIds: Set<String> = emptySet()): Set<String> =
        if (isSeeded) enabledModelIds else fallbackCatalogIds

    /** Returns true when [modelId] is enabled under the current seeded/fallback rules. */
    fun isEnabled(
        modelId: String,
        fallbackCatalogIds: Set<String> = emptySet(),
    ): Boolean {
        val normalized = modelId.trim()
        return normalized.isNotEmpty() && normalized in effectiveEnabledIds(fallbackCatalogIds)
    }

    /**
     * Returns a seeded copy with [modelId] enabled or disabled.
     *
     * Requires [modelId] to be already trimmed and non-blank so normalization
     * stays owned by the caller entry boundary rather than being silently repaired here.
     *
     * When this state is unseeded, [unseededBaselineIds] (normalized here) forms
     * the base set so the caller's seed baseline and the toggle land in one
     * atomic state transition; a seeded state ignores [unseededBaselineIds].
     */
    fun withModelEnabled(
        modelId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String> = emptySet(),
    ): EnabledModelsState {
        require(modelId.isNotEmpty() && modelId == modelId.trim()) {
            "modelId must be non-blank and trimmed"
        }
        val baseIds =
            if (isSeeded) {
                enabledModelIds
            } else {
                enabledModelIds + EnabledModelsPolicy.normalizeIds(unseededBaselineIds)
            }
        val updated =
            if (enabled) {
                baseIds + modelId
            } else {
                baseIds - modelId
            }
        return EnabledModelsState(enabledModelIds = updated, isSeeded = true)
    }

    /**
     * Applies one-time seeding with [starterModelIds] in a single transition.
     *
     * Returns the updated state paired with [SeedEnabledModelsOutcome.Seeded] on a
     * successful seed. When already seeded or when [starterModelIds] normalizes to
     * empty, returns `this` paired with the matching outcome, ensuring an empty
     * seed input never locks out real starter seeding.
     */
    fun seededWith(starterModelIds: Set<String>): Pair<EnabledModelsState, SeedEnabledModelsOutcome> {
        val sanitized = EnabledModelsPolicy.normalizeIds(starterModelIds)
        return when {
            isSeeded -> this to SeedEnabledModelsOutcome.AlreadySeeded
            sanitized.isEmpty() -> this to SeedEnabledModelsOutcome.EmptyStarterIds
            else -> EnabledModelsState(enabledModelIds = sanitized, isSeeded = true) to SeedEnabledModelsOutcome.Seeded
        }
    }

    /**
     * Returns true when [modelId] may be assigned to a `PROVIDED` slot.
     *
     * An unseeded state admits every id; a seeded state admits only enabled ids.
     */
    fun admitsAssignment(modelId: String): Boolean = !isSeeded || isEnabled(modelId)

    companion object {
        /** Builds a validated state from raw persisted strings at the storage boundary. */
        fun fromRaw(
            rawIds: Iterable<String>,
            isSeeded: Boolean,
        ): EnabledModelsState =
            EnabledModelsState(
                enabledModelIds = EnabledModelsPolicy.normalizeIds(rawIds),
                isSeeded = isSeeded,
            )
    }
}

/**
 * Outcome of attempting to toggle a model's enabled state.
 *
 * [BlockedByActiveAssignments] reports every `PROVIDED` slot that must be reassigned
 * before the model can be disabled, and [InvalidModelId] rejects blank input before storage.
 */
sealed interface SetEnabledModelOutcome {
    data object Updated : SetEnabledModelOutcome

    data class BlockedByActiveAssignments(
        val assignedSlots: Set<ModelType>,
    ) : SetEnabledModelOutcome

    data object InvalidModelId : SetEnabledModelOutcome
}

/**
 * Outcome of attempting one-time starter seeding of the Enabled Models allowlist.
 *
 * [EmptyStarterIds] reports input that normalized to empty; the store stays
 * unseeded so callers retry once a real catalog is loaded.
 */
sealed interface SeedEnabledModelsOutcome {
    data object Seeded : SeedEnabledModelsOutcome

    data object AlreadySeeded : SeedEnabledModelsOutcome

    data object EmptyStarterIds : SeedEnabledModelsOutcome
}

/**
 * Pure policy helpers for the Enabled Models allowlist.
 *
 * Only [ModelSource.PROVIDED] rows participate because local and BYOK credentials
 * are managed in their own tables and never gated by the cloud catalog allowlist.
 */
object EnabledModelsPolicy {
    /** Trims entries, removes blanks, and deduplicates while preserving iteration order. */
    fun normalizeIds(ids: Iterable<String>): Set<String> {
        val normalized = LinkedHashSet<String>()
        for (raw in ids) {
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty()) {
                normalized.add(trimmed)
            }
        }
        return normalized
    }

    /** Returns every `PROVIDED` slot currently assigned to [modelId]. */
    fun activeProvidedSlotsForModel(
        modelId: String,
        assignments: List<DefaultModelAssignment>,
    ): Set<ModelType> {
        val normalized = modelId.trim()
        if (normalized.isEmpty()) return emptySet()
        return assignments
            .filter { assignment ->
                assignment.source == ModelSource.PROVIDED &&
                    assignment.providedModelId?.trim() == normalized
            }.mapTo(LinkedHashSet()) { it.modelType }
    }

    /** Returns the normalized model ids currently assigned to any `PROVIDED` slot. */
    fun assignedProvidedModelIds(assignments: List<DefaultModelAssignment>): Set<String> =
        normalizeIds(
            assignments.mapNotNull { assignment ->
                assignment.providedModelId.takeIf { assignment.source == ModelSource.PROVIDED }
            },
        )
}
