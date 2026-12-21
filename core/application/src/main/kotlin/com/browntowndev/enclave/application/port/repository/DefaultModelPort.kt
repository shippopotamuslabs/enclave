package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow

interface DefaultModelPort {
    suspend fun getDefault(modelType: ModelType): DefaultModelAssignment?

    fun observeDefaults(): Flow<List<DefaultModelAssignment>>

    /**
     * Assigns [target] to the [modelType] slot. The sealed [target] owns the
     * exactly-one-target invariant by construction (ENC-1152); implementations
     * map it onto the persisted columns without widening this signature for
     * future source variants.
     */
    suspend fun setDefault(
        modelType: ModelType,
        target: DefaultModelTarget,
    )

    suspend fun clearDefault(modelType: ModelType)
}
