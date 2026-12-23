package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.EnabledModelsState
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
     * Requires [modelId] to be non-blank and already trimmed.
     */
    suspend fun setModelEnabled(
        modelId: String,
        enabled: Boolean,
    )

    /**
     * One-time idempotent seeding with normalized [starterModelIds].
     *
     * Returns `false` without marking seeded when already seeded or when
     * [starterModelIds] normalizes to empty.
     */
    suspend fun seedIfUnseeded(starterModelIds: Set<String>): Boolean

    /** Clears persisted ids and resets the store to the unseeded state. */
    suspend fun clear()
}
