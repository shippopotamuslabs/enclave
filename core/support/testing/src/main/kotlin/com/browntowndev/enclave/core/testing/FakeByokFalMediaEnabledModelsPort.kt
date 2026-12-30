package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.ByokFalMediaEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import kotlinx.coroutines.flow.Flow

/**
 * In-memory [ByokFalMediaEnabledModelsPort] fake (ENC-1315). Delegates to
 * [FakeProvidedMediaEnabledModelsPort] so state transitions match the
 * DataStore semantics exactly.
 */
class FakeByokFalMediaEnabledModelsPort(
    initialState: ProvidedMediaEnabledModelsState = ProvidedMediaEnabledModelsState(),
) : ByokFalMediaEnabledModelsPort {
    private val delegate = FakeProvidedMediaEnabledModelsPort(initialState)

    override fun observeState(): Flow<ProvidedMediaEnabledModelsState> = delegate.observeState()

    override suspend fun getState(): ProvidedMediaEnabledModelsState = delegate.getState()

    override suspend fun setModelEnabled(
        modelId: String,
        enabled: Boolean,
        unseededBaselineIds: Set<String>,
    ) = delegate.setModelEnabled(modelId, enabled, unseededBaselineIds)

    override suspend fun clear() = delegate.clear()
}
