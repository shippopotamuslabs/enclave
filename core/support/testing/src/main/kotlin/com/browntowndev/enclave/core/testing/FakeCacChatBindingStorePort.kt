package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory [CacChatBindingStorePort] fake for CAC lifecycle tests (ENC-388). */
class FakeCacChatBindingStorePort : CacChatBindingStorePort {
    private val bindingsFlow = MutableStateFlow<Map<String, CacChatBinding>>(emptyMap())

    val pendingStopChatIds: List<String>
        get() =
            bindingsFlow.value.values
                .filter { it.pendingStop }
                .map { it.chatId }

    fun stored(chatId: String): CacChatBinding? = bindingsFlow.value[chatId]

    /** Synchronous seed for tests and for [FakeCacSessionLifecyclePort] sharing this store. */
    fun seed(binding: CacChatBinding) {
        bindingsFlow.value = bindingsFlow.value + (binding.chatId to binding)
    }

    override suspend fun get(chatId: String): CacChatBinding? = bindingsFlow.value[chatId]

    override fun observe(chatId: String): Flow<CacChatBinding?> = bindingsFlow.map { it[chatId] }

    override suspend fun upsert(binding: CacChatBinding) {
        // Workdir persists with the binding since schema v7 (ENC-394),
        // so the fake stores the binding as handed over.
        bindingsFlow.value = bindingsFlow.value + (binding.chatId to binding)
    }

    override suspend fun delete(chatId: String) {
        bindingsFlow.value = bindingsFlow.value - chatId
    }

    override suspend fun markPendingStop(
        chatId: String,
        requestedAtEpochMs: Long,
    ) {
        val existing = bindingsFlow.value[chatId] ?: return
        upsert(existing.copy(pendingStop = true, updatedAtEpochMs = requestedAtEpochMs))
    }

    override suspend fun listAll(): List<CacChatBinding> = bindingsFlow.value.values.toList()
}
