package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.SeedEnabledModelsOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * In-memory [EnabledModelsPort] fake delegating state transitions to [EnabledModelsState]
 * so it matches DataStore semantics (ENC-664), with seed, failure, and clear controls.
 */
class FakeEnabledModelsPort(
    initialState: EnabledModelsState = EnabledModelsState(),
) : EnabledModelsPort {
    private val state = MutableStateFlow(initialState)

    /** When non-null, port operations throw this exception. */
    var failure: Throwable? = null

    /** Replaces the persisted state immediately (bypasses one-time seeding checks). */
    fun seed(newState: EnabledModelsState) {
        state.value = newState
    }

    override fun observeState(): Flow<EnabledModelsState> =
        state.map { current ->
            failure?.let { throw it }
            current
        }

    override suspend fun getState(): EnabledModelsState {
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

    override suspend fun seedIfUnseeded(starterModelIds: Set<String>): SeedEnabledModelsOutcome {
        failure?.let { throw it }
        var outcome: SeedEnabledModelsOutcome = SeedEnabledModelsOutcome.Seeded
        state.update { current ->
            outcome = current.seedOutcome(starterModelIds)
            val (updated, _) = current.seededWith(starterModelIds)
            updated
        }
        return outcome
    }

    override suspend fun clear() {
        failure?.let { throw it }
        state.value = EnabledModelsState()
    }
}
