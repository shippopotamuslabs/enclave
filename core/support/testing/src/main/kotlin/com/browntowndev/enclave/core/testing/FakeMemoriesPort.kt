package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** In-memory [MemoriesPort] fake (ENC-17). Search returns insertion order. */
class FakeMemoriesPort(
    initial: List<Memory> = emptyList(),
) : MemoriesPort {
    private val state = MutableStateFlow(initial)

    fun seed(memories: List<Memory>) {
        state.value = memories
    }

    val insertCalls = mutableListOf<Pair<MemoryCategory, String>>()
    val updateCalls = mutableListOf<Triple<String, String, MemoryCategory?>>()
    val deleteCalls = mutableListOf<String>()

    override fun getAllMemoriesFlow(): Flow<List<Memory>> = state.asStateFlow()

    override suspend fun getCoreMemories(): List<Memory> =
        state.value.filter { it.category in setOf(MemoryCategory.CORE_IDENTITY, MemoryCategory.PREFERENCES, MemoryCategory.PSYCH_PROFILE) }

    override suspend fun insertMemory(category: MemoryCategory, content: String): Memory {
        insertCalls += category to content
        val now = System.currentTimeMillis()
        val memory =
            Memory(
                id = UUID.randomUUID().toString(),
                category = category,
                content = content,
                createdAt = now,
                updatedAt = now,
            )
        state.value = state.value + memory
        return memory
    }

    /** When set, [updateMemory] throws this instead of updating (ENC-1184). */
    var updateFailure: Throwable? = null

    override suspend fun updateMemory(id: String, content: String, category: MemoryCategory?) {
        updateCalls += Triple(id, content, category)
        updateFailure?.let { throw it }
        state.value =
            state.value.map { memory ->
                if (memory.id == id) memory.copy(content = content, category = category ?: memory.category) else memory
            }
    }

    override suspend fun getMemoryById(id: String): Memory? = state.value.firstOrNull { it.id == id }

    /** When set, [deleteMemory] throws this instead of deleting (ENC-28, data batch). */
    var deleteFailure: Throwable? = null

    override suspend fun deleteMemory(id: String) {
        deleteFailure?.let { throw it }
        deleteCalls += id
        state.value = state.value.filterNot { it.id == id }
    }

    override suspend fun deleteAllMemories() {
        state.value = emptyList()
    }

    override suspend fun searchMemories(
        queryVector: FloatArray,
        limit: Int,
        maxDistance: Float?,
        excludeCategories: Set<MemoryCategory>,
    ): List<Memory> =
        state.value.filterNot { it.category in excludeCategories }.take(limit)
}
