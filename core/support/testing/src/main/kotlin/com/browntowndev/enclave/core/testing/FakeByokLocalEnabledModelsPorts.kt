package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.ByokEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * In-memory [ByokEnabledModelsPort] fake delegating state transitions to
 * [ByokEnabledModelsState] so it matches DataStore semantics (ENC-1045).
 */
class FakeByokEnabledModelsPort(
    initialState: ByokEnabledModelsState = ByokEnabledModelsState(),
) : ByokEnabledModelsPort {
    private val state = MutableStateFlow(initialState)

    /** When non-null, port operations throw this exception. */
    var failure: Throwable? = null

    /** Replaces the persisted state immediately. */
    fun seed(newState: ByokEnabledModelsState) {
        state.value = newState
    }

    override fun observeState(): Flow<ByokEnabledModelsState> =
        state.map { current ->
            failure?.let { throw it }
            current
        }

    override suspend fun getState(): ByokEnabledModelsState {
        failure?.let { throw it }
        return state.value
    }

    override suspend fun setModelEnabled(
        configId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String>,
    ) {
        failure?.let { throw it }
        state.update { current ->
            current.withConfigEnabled(
                configId = configId,
                enabled = enabled,
                unseededBaselineIds = unseededBaselineIds,
            )
        }
    }

    override suspend fun clear() {
        failure?.let { throw it }
        state.value = ByokEnabledModelsState()
    }
}

/**
 * In-memory [LocalEnabledModelsPort] fake delegating state transitions to
 * [LocalEnabledModelsState] so it matches DataStore semantics (ENC-1045).
 */
class FakeLocalEnabledModelsPort(
    initialState: LocalEnabledModelsState = LocalEnabledModelsState(),
) : LocalEnabledModelsPort {
    private val state = MutableStateFlow(initialState)

    /** When non-null, port operations throw this exception. */
    var failure: Throwable? = null

    /** Replaces the persisted state immediately. */
    fun seed(newState: LocalEnabledModelsState) {
        state.value = newState
    }

    override fun observeState(): Flow<LocalEnabledModelsState> =
        state.map { current ->
            failure?.let { throw it }
            current
        }

    override suspend fun getState(): LocalEnabledModelsState {
        failure?.let { throw it }
        return state.value
    }

    override suspend fun setModelEnabled(
        configId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String>,
    ) {
        failure?.let { throw it }
        state.update { current ->
            current.withConfigEnabled(
                configId = configId,
                enabled = enabled,
                unseededBaselineIds = unseededBaselineIds,
            )
        }
    }

    override suspend fun clear() {
        failure?.let { throw it }
        state.value = LocalEnabledModelsState()
    }
}
