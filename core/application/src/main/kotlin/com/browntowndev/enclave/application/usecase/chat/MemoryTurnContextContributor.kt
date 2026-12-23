package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.domain.model.memory.MemoryRetrievalPolicy

/** Local lane: memory retrieval runs before any external dispatch. */
class MemoryTurnContextContributor(
    private val memoriesRepository: MemoriesPort,
) : TurnContextContributor {
    override val lane: TurnContextLane = TurnContextLane.LOCAL

    override suspend fun contribute(context: TurnContext): TurnContextContribution {
        val coreMemories = memoriesRepository.getCoreMemories()
        val retrievedMemories =
            context.embedding?.let { embedding ->
                memoriesRepository.searchMemories(
                    queryVector = embedding,
                    limit = MemoryRetrievalPolicy.CHAT_RETRIEVAL_LIMIT,
                    maxDistance = MemoryRetrievalPolicy.MAX_L2_DISTANCE,
                    excludeCategories = MemoryRetrievalPolicy.CHAT_EXCLUDED_CATEGORIES,
                )
            } ?: emptyList()
        return TurnContextContribution.MemoryContribution(
            coreMemories = coreMemories,
            retrievedMemories = retrievedMemories,
        )
    }
}
