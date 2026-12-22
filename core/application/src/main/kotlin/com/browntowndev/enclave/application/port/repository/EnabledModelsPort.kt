package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.SeedEnabledModelsOutcome
import kotlinx.coroutines.flow.Flow

/**
 * Persistence boundary for the user's Enabled Models allowlist (ENC-664).
 */
interface EnabledModelsPort {
    /** Emits the persisted allowlist state whenever it changes. */
    fun observeState(): Flow<EnabledModelsState>

    /** Reads the current persisted allowlist state. */
    suspend fun getState(): EnabledModelsState

    /**
     * Enables or disables [modelId] and marks the store as seeded.
     *
     * Requires [modelId] to be non-blank and already trimmed. When the store
     * is unseeded, [unseededBaselineIds] is applied as the base set in the same
     * atomic write so observers see exactly one emission; a seeded store
     * ignores [unseededBaselineIds].
     */
    suspend fun setModelEnabled(
        modelId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String> = emptySet(),
    )

    /**
     * One-time idempotent seeding with normalized [starterModelIds].
     *
     * Returns [SeedEnabledModelsOutcome.EmptyStarterIds] without marking seeded
     * when [starterModelIds] normalizes to empty.
     */
    suspend fun seedIfUnseeded(starterModelIds: Set<String>): SeedEnabledModelsOutcome

    /** Clears persisted ids and resets the store to the unseeded state. */
    suspend fun clear()
}
