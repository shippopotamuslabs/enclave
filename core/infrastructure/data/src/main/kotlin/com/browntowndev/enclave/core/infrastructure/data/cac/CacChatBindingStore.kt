package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Room-backed [CacChatBindingStorePort] (ENC-388): entity<->domain mapping
 * only; all lifecycle policy lives in the application-layer service.
 * The persistence-only stop_requested_at column is preserved across upserts
 * while a binding remains tombstoned.
 */
@Singleton
class CacChatBindingStore
    @Inject
    constructor(
        private val bindingDao: CacChatBindingDao,
    ) : CacChatBindingStorePort {
        override suspend fun get(chatId: String): CacChatBinding? = bindingDao.getByChatId(chatId)?.toDomain()

        override fun observe(chatId: String): Flow<CacChatBinding?> = bindingDao.observeByChatId(chatId).map { it?.toDomain() }

        override suspend fun upsert(binding: CacChatBinding) {
            val stopRequestedAt =
                bindingDao.getByChatId(binding.chatId)?.stopRequestedAt?.takeIf { binding.pendingStop }
            bindingDao.upsert(binding.toEntity(stopRequestedAt = stopRequestedAt))
        }

        override suspend fun delete(chatId: String) {
            bindingDao.deleteByChatId(chatId)
        }

        override suspend fun markPendingStop(
            chatId: String,
            requestedAtEpochMs: Long,
        ) {
            bindingDao.markPendingStop(
                chatId,
                requestedAt = requestedAtEpochMs,
                updatedAt = requestedAtEpochMs,
            )
        }

        override suspend fun listAll(): List<CacChatBinding> = bindingDao.getAll().map { it.toDomain() }
    }
