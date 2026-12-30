package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.ProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * In-memory [ProvidedMediaEnabledModelsPort] fake delegating state transitions
 * to [ProvidedMediaEnabledModelsState] so it matches DataStore semantics
 * (ENC-1158).
 */
class FakeProvidedMediaEnabledModelsPort(
    initialState: ProvidedMediaEnabledModelsState = ProvidedMediaEnabledModelsState(),
) : ProvidedMediaEnabledModelsPort {
    private val state = MutableStateFlow(initialState)

    /** When non-null, port operations throw this exception. */
    var failure: Throwable? = null

    /** Replaces the persisted state immediately. */
    fun seed(newState: ProvidedMediaEnabledModelsState) {
        state.value = newState
    }

    override fun observeState(): Flow<ProvidedMediaEnabledModelsState> =
        state.map { current ->
            failure?.let { throw it }
            current
        }

    override suspend fun getState(): ProvidedMediaEnabledModelsState {
        failure?.let { throw it }
        return state.value
    }

    override suspend fun setModelEnabled(
        modelId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String>,
    ) {
        failure?.let { throw it }
        state.update { current ->
            current.withModelEnabled(
                modelId = modelId,
                enabled = enabled,
                unseededBaselineIds = unseededBaselineIds,
            )
        }
    }

    override suspend fun setModelDisabledOverride(
        modelId: String,
        disabled: Boolean,
    ) {
        failure?.let { throw it }
        state.update { current ->
            current.withModelDisabledOverride(modelId = modelId, disabled = disabled)
        }
    }

    override suspend fun clear() {
        failure?.let { throw it }
        state.value = ProvidedMediaEnabledModelsState()
    }
}
