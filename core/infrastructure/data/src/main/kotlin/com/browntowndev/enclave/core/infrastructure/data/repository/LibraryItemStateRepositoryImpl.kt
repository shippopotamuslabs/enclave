package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.library.toStateDomain
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [LibraryItemStatePort] adapter (ENC-1088): reads and writes the per-item
 * interactive state record. Saves are last-write-wins by timestamp; accepted
 * writes are field-encrypted and queued for cloud sync.
 */
@Singleton
class LibraryItemStateRepositoryImpl
    @Inject
    constructor(
        private val libraryItemStateDao: LibraryItemStateDao,
        private val healer: SensitivePersistenceSelfHealer,
        private val syncTrigger: CloudSyncTrigger,
    ) : LibraryItemStatePort {
        override suspend fun getState(itemId: String): LibraryItemState? {
            val entity = libraryItemStateDao.getStateByItemId(itemId) ?: return null
            return SensitiveEntityFieldEncryptors.decrypt(entity, healer, null).toStateDomain()
        }

        override suspend fun saveState(state: LibraryItemState): Boolean {
            val existing = libraryItemStateDao.getStateIncludingDeleted(state.itemId)
            if (existing != null && state.updatedAtMillis <= existing.updatedAt) return false
            val entity =
                LibraryItemStateEntity(
                    itemId = state.itemId,
                    stateJson = state.stateJson,
                    updatedAt = state.updatedAtMillis,
                    pendingSync = 1,
                    syncStatus = "LOCAL_ONLY",
                    deleted = 0,
                )
            libraryItemStateDao.upsertState(SensitiveEntityFieldEncryptors.encrypt(entity, healer))
            syncTrigger.trigger()
            return true
        }

        override suspend fun deleteStatesForItems(itemIds: List<String>) {
            if (itemIds.isEmpty()) return
            libraryItemStateDao.softDeleteStatesForItems(itemIds)
        }
    }
