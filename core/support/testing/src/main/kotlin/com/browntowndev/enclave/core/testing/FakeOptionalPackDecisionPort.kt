package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** In-memory [OptionalPackDecisionPort] fake (ENC-858). */
class FakeOptionalPackDecisionPort(
    initialDecisions: Map<String, OptionalPackDecision> = emptyMap(),
) : OptionalPackDecisionPort {
    private val decisions = MutableStateFlow(initialDecisions.filterValues { it != OptionalPackDecision.NOT_CHOSEN })

    override fun observeDecisions(): Flow<Map<String, OptionalPackDecision>> = decisions.asStateFlow()

    override suspend fun getDecisions(): Map<String, OptionalPackDecision> = decisions.value

    override suspend fun getDecision(packId: String): OptionalPackDecision =
        decisions.value[packId] ?: OptionalPackDecision.NOT_CHOSEN

    override suspend fun setDecision(
        packId: String,
        decision: OptionalPackDecision,
    ) {
        decisions.update { current ->
            if (decision == OptionalPackDecision.NOT_CHOSEN) {
                current - packId
            } else {
                current + (packId to decision)
            }
        }
    }
}
