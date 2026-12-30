package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import kotlinx.coroutines.flow.Flow

/**
 * Persistence boundary for the BYOK Fal media enabled-models allowlist
 * (ENC-1315). Separate DataStore set from the Provided Fal allowlist,
 * mirroring its semantics: unseeded means every discovered BYOK Fal model
 * is enabled. Keys are composite `<credentialAlias>|<modelId>` so one
 * user's vault credential never enables another credential's models.
 */
interface ByokFalMediaEnabledModelsPort {
    fun observeState(): Flow<ProvidedMediaEnabledModelsState>

    suspend fun getState(): ProvidedMediaEnabledModelsState

    suspend fun setModelEnabled(
        modelId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String> = emptySet(),
    )

    suspend fun clear()
}

/** Composite enabled-state key for one BYOK Fal catalog model. */
fun byokFalMediaEnabledKey(credentialAlias: String, modelId: String): String =
    "${credentialAlias.trim()}|${modelId.trim()}"
