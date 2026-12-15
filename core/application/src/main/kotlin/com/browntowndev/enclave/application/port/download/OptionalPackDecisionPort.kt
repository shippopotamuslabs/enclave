package com.browntowndev.enclave.application.port.download

import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import kotlinx.coroutines.flow.Flow

/**
 * Persists per-pack user decisions (`not_chosen`, `declined`, `chosen`) for optional model packs
 * and standalone optional local models.
 */
interface OptionalPackDecisionPort {
    fun observeDecisions(): Flow<Map<String, OptionalPackDecision>>

    suspend fun getDecisions(): Map<String, OptionalPackDecision>

    suspend fun getDecision(packId: String): OptionalPackDecision

    suspend fun setDecision(
        packId: String,
        decision: OptionalPackDecision,
    )

    /**
     * Writes multiple decisions as one logical operation. Implementations backed by a
     * transactional store should override this with a single update; the default delegates
     * to single-item writes for test doubles that do not need atomicity.
     */
    suspend fun setDecisions(decisions: Map<String, OptionalPackDecision>) {
        decisions.forEach { (packId, decision) -> setDecision(packId, decision) }
    }
}
