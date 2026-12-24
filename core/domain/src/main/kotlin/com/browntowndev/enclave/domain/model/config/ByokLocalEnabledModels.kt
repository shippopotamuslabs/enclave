package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Persisted state of the BYOK (OpenRouter) enabled-presets allowlist (ENC-1045).
 *
 * Separate DataStore set from the Provided [EnabledModelsState] (ENC-664):
 * unseeded means every OpenRouter BYOK configuration id is enabled (no starter
 * curation). The first toggle seeds the set from the caller-supplied visible
 * baseline in one atomic transition; once seeded, membership is authoritative,
 * including an explicitly empty set. Ids are `ApiModelConfigurationId` values.
 *
 * Every entry in [enabledConfigIds] is guaranteed non-blank and already trimmed;
 * raw storage values enter through [fromRaw].
 */
data class ByokEnabledModelsState(
    val enabledConfigIds: Set<String> = emptySet(),
    val isSeeded: Boolean = false,
) {
    init {
        require(enabledConfigIds.all { it.isNotEmpty() && it == it.trim() }) {
            "enabledConfigIds must contain only non-blank, trimmed config ids"
        }
    }

    /** Returns the authoritative allowlist when seeded, or [fallbackConfigIds] otherwise. */
    fun effectiveEnabledIds(fallbackConfigIds: Set<String> = emptySet()): Set<String> =
        if (isSeeded) enabledConfigIds else fallbackConfigIds

    /** Returns true when [configId] is enabled under the current seeded/fallback rules. */
    fun isEnabled(
        configId: String,
        fallbackConfigIds: Set<String> = emptySet(),
    ): Boolean {
        val normalized = configId.trim()
        return normalized.isNotEmpty() && normalized in effectiveEnabledIds(fallbackConfigIds)
    }

    /**
     * Returns a seeded copy with [configId] enabled or disabled.
     *
     * Requires [configId] to be non-blank and already trimmed. When unseeded,
     * [unseededBaselineIds] (normalized here) forms the base set so disabling X
     * seeds with (baseline - X) and enabling seeds with the full baseline plus X.
     */
    fun withConfigEnabled(
        configId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String> = emptySet(),
    ): ByokEnabledModelsState {
        require(configId.isNotEmpty() && configId == configId.trim()) {
            "configId must be non-blank and trimmed"
        }
        val baseIds =
            if (isSeeded) {
                enabledConfigIds
            } else {
                enabledConfigIds + ByokEnabledModelsPolicy.normalizeIds(unseededBaselineIds)
            }
        val updated = if (enabled) baseIds + configId else baseIds - configId
        return ByokEnabledModelsState(enabledConfigIds = updated, isSeeded = true)
    }

    /** Returns true when [configId] may be assigned: unseeded admits every id, seeded admits only enabled ids. */
    fun admitsAssignment(configId: String): Boolean = !isSeeded || isEnabled(configId)

    companion object {
        /** Builds a validated state from raw persisted strings at the storage boundary. */
        fun fromRaw(
            rawIds: Iterable<String>,
            isSeeded: Boolean,
        ): ByokEnabledModelsState =
            ByokEnabledModelsState(
                enabledConfigIds = ByokEnabledModelsPolicy.normalizeIds(rawIds),
                isSeeded = isSeeded,
            )
    }
}

/**
 * Persisted state of the local-models enabled-configurations allowlist (ENC-1045).
 *
 * Separate DataStore set mirroring [ByokEnabledModelsState]: unseeded means
 * every local configuration id is enabled. Ids are `LocalModelConfigurationId`
 * values.
 */
data class LocalEnabledModelsState(
    val enabledConfigIds: Set<String> = emptySet(),
    val isSeeded: Boolean = false,
) {
    init {
        require(enabledConfigIds.all { it.isNotEmpty() && it == it.trim() }) {
            "enabledConfigIds must contain only non-blank, trimmed config ids"
        }
    }

    /** Returns the authoritative allowlist when seeded, or [fallbackConfigIds] otherwise. */
    fun effectiveEnabledIds(fallbackConfigIds: Set<String> = emptySet()): Set<String> =
        if (isSeeded) enabledConfigIds else fallbackConfigIds

    /** Returns true when [configId] is enabled under the current seeded/fallback rules. */
    fun isEnabled(
        configId: String,
        fallbackConfigIds: Set<String> = emptySet(),
    ): Boolean {
        val normalized = configId.trim()
        return normalized.isNotEmpty() && normalized in effectiveEnabledIds(fallbackConfigIds)
    }

    /**
     * Returns a seeded copy with [configId] enabled or disabled.
     *
     * Requires [configId] to be non-blank and already trimmed. When unseeded,
     * [unseededBaselineIds] (normalized here) forms the base set.
     */
    fun withConfigEnabled(
        configId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String> = emptySet(),
    ): LocalEnabledModelsState {
        require(configId.isNotEmpty() && configId == configId.trim()) {
            "configId must be non-blank and trimmed"
        }
        val baseIds =
            if (isSeeded) {
                enabledConfigIds
            } else {
                enabledConfigIds + LocalEnabledModelsPolicy.normalizeIds(unseededBaselineIds)
            }
        val updated = if (enabled) baseIds + configId else baseIds - configId
        return LocalEnabledModelsState(enabledConfigIds = updated, isSeeded = true)
    }

    /** Returns true when [configId] may be assigned: unseeded admits every id, seeded admits only enabled ids. */
    fun admitsAssignment(configId: String): Boolean = !isSeeded || isEnabled(configId)

    companion object {
        /** Builds a validated state from raw persisted strings at the storage boundary. */
        fun fromRaw(
            rawIds: Iterable<String>,
            isSeeded: Boolean,
        ): LocalEnabledModelsState =
            LocalEnabledModelsState(
                enabledConfigIds = LocalEnabledModelsPolicy.normalizeIds(rawIds),
                isSeeded = isSeeded,
            )
    }
}

/** Outcome of toggling one BYOK (OpenRouter) configuration in the allowlist. */
sealed interface SetByokModelEnabledOutcome {
    data object Updated : SetByokModelEnabledOutcome

    data class BlockedByActiveAssignments(
        val assignedSlots: Set<ModelType>,
    ) : SetByokModelEnabledOutcome

    data object InvalidModelId : SetByokModelEnabledOutcome
}

/** Outcome of toggling one local configuration in the allowlist. */
sealed interface SetLocalModelEnabledOutcome {
    data object Updated : SetLocalModelEnabledOutcome

    data class BlockedByActiveAssignments(
        val assignedSlots: Set<ModelType>,
    ) : SetLocalModelEnabledOutcome

    data object InvalidModelId : SetLocalModelEnabledOutcome
}

/** Pure policy helpers for the BYOK enabled-presets allowlist (ENC-1045). */
object ByokEnabledModelsPolicy {
    /** Trims entries, removes blanks, and deduplicates while preserving iteration order. */
    fun normalizeIds(ids: Iterable<String>): Set<String> = EnabledModelsPolicy.normalizeIds(ids)

    /** Returns every slot currently assigned to the API configuration [configId]. */
    fun activeApiSlotsForModel(
        configId: String,
        assignments: List<DefaultModelAssignment>,
    ): Set<ModelType> {
        val normalized = configId.trim()
        if (normalized.isEmpty()) return emptySet()
        return assignments
            .filter { assignment -> assignment.apiConfigId?.value?.trim() == normalized }
            .mapTo(LinkedHashSet()) { it.modelType }
    }

    /** Returns the normalized API configuration ids currently assigned to any slot. */
    fun assignedApiConfigIds(assignments: List<DefaultModelAssignment>): Set<String> =
        normalizeIds(assignments.mapNotNull { it.apiConfigId?.value })
}

/** Pure policy helpers for the local enabled-models allowlist (ENC-1045). */
object LocalEnabledModelsPolicy {
    /** Trims entries, removes blanks, and deduplicates while preserving iteration order. */
    fun normalizeIds(ids: Iterable<String>): Set<String> = EnabledModelsPolicy.normalizeIds(ids)

    /** Returns every slot currently assigned to the local configuration [configId]. */
    fun activeLocalSlotsForModel(
        configId: String,
        assignments: List<DefaultModelAssignment>,
    ): Set<ModelType> {
        val normalized = configId.trim()
        if (normalized.isEmpty()) return emptySet()
        return assignments
            .filter { assignment -> assignment.localConfigId?.value?.trim() == normalized }
            .mapTo(LinkedHashSet()) { it.modelType }
    }

    /** Returns the normalized local configuration ids currently assigned to any slot. */
    fun assignedLocalConfigIds(assignments: List<DefaultModelAssignment>): Set<String> =
        normalizeIds(assignments.mapNotNull { it.localConfigId?.value })
}
