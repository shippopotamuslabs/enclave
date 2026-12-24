package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import kotlinx.coroutines.flow.Flow

/**
 * Persistence boundary for the BYOK (OpenRouter) enabled-presets allowlist (ENC-1045).
 * Separate DataStore set from the Provided [EnabledModelsPort]; no starter seeding.
 */
interface ByokEnabledModelsPort {
    /** Emits the persisted allowlist state whenever it changes. */
    fun observeState(): Flow<ByokEnabledModelsState>

    /** Reads the current persisted allowlist state. */
    suspend fun getState(): ByokEnabledModelsState

    /**
     * Enables or disables [configId] and marks the store as seeded.
     *
     * Requires [configId] to be non-blank and already trimmed. When the store
     * is unseeded, [unseededBaselineIds] is applied as the base set in the same
     * atomic write; a seeded store ignores [unseededBaselineIds].
     */
    suspend fun setModelEnabled(
        configId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String> = emptySet(),
    )

    /** Clears persisted ids and resets the store to the unseeded state. */
    suspend fun clear()
}

/**
 * Persistence boundary for the local enabled-models allowlist (ENC-1045).
 * Separate DataStore set from the Provided [EnabledModelsPort]; no starter seeding.
 */
interface LocalEnabledModelsPort {
    /** Emits the persisted allowlist state whenever it changes. */
    fun observeState(): Flow<LocalEnabledModelsState>

    /** Reads the current persisted allowlist state. */
    suspend fun getState(): LocalEnabledModelsState

    /**
     * Enables or disables [configId] and marks the store as seeded.
     *
     * Requires [configId] to be non-blank and already trimmed. When the store
     * is unseeded, [unseededBaselineIds] is applied as the base set in the same
     * atomic write; a seeded store ignores [unseededBaselineIds].
     */
    suspend fun setModelEnabled(
        configId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String> = emptySet(),
    )

    /** Clears persisted ids and resets the store to the unseeded state. */
    suspend fun clear()
}
