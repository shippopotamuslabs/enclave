package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import kotlinx.coroutines.flow.Flow

/**
 * Persistence boundary for the provided-media (live Fal catalog)
 * enabled-models allowlist (ENC-1158). Separate DataStore set from the
 * Provided chat, BYOK, and Local allowlists; no Room involvement.
 */
interface ProvidedMediaEnabledModelsPort {
    /** Emits the persisted allowlist state whenever it changes. */
    fun observeState(): Flow<ProvidedMediaEnabledModelsState>

    /** Reads the current persisted allowlist state. */
    suspend fun getState(): ProvidedMediaEnabledModelsState

    /**
     * Enables or disables [modelId] and marks the store as seeded.
     *
     * Requires [modelId] to be non-blank and already trimmed. When the store
     * is unseeded, [unseededBaselineIds] is applied as the base set in the same
     * atomic write; a seeded store ignores [unseededBaselineIds].
     */
    suspend fun setModelEnabled(
        modelId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String> = emptySet(),
    )

    /** Records an explicit disable override without seeding a partial catalog allowlist. */
    suspend fun setModelDisabledOverride(
        modelId: String,
        disabled: Boolean,
    )

    /** Clears persisted ids and resets the store to the unseeded state. */
    suspend fun clear()
}
