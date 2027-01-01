package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.LibraryFolderPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.library.toDomain
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.library.LibraryFolder
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapLatest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryFolderRepositoryImpl
    // Hilt DI constructor: each parameter is a distinct DAO/port dependency.
    // ENC-1433: Hilt @Inject constructor; each parameter is a distinct injected port, DAO, or use case, so grouping would hide the DI graph.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val libraryFolderDao: LibraryFolderDao,
        private val libraryItemMutationDao: LibraryItemMutationDao,
        private val transactionProvider: TransactionProviderPort,
        private val healer: SensitivePersistenceSelfHealer,
        private val readRepairSink: SensitiveRoomRepairSink,
        private val syncTrigger: CloudSyncTrigger,
        private val clock: Clock,
    ) : LibraryFolderPort {
        @OptIn(ExperimentalCoroutinesApi::class)
        override fun observeFolders(segment: LibrarySegment): Flow<List<LibraryFolder>> =
            libraryFolderDao.observeFolders(segment.name).mapLatest { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs).toDomain() }
                readRepairSink.apply(repairs)
                out
            }

        @OptIn(ExperimentalCoroutinesApi::class)
        override fun observeAllFolders(): Flow<List<LibraryFolder>> =
            libraryFolderDao.observeFolders(null).mapLatest { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs).toDomain() }
                readRepairSink.apply(repairs)
                out
            }

        override suspend fun getFolderById(id: String): LibraryFolder? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = libraryFolderDao.getFolderById(id)?.let { SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs).toDomain() }
            readRepairSink.apply(repairs)
            return out
        }

        override suspend fun createFolder(
            name: String,
            segment: LibrarySegment,
        ): LibraryFolder {
            val now = clock.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            val plain =
                LibraryFolderEntity(
                    id = id,
                    name = name.trim(),
                    segment = segment.name,
                    createdAt = now,
                    updatedAt = now,
                    pendingSync = 1,
                )
            val encrypted = SensitiveEntityFieldEncryptors.encrypt(plain, healer)
            libraryFolderDao.upsertFolder(
                id = encrypted.id,
                name = encrypted.name,
                segment = encrypted.segment,
                createdAt = encrypted.createdAt,
                updatedAt = encrypted.updatedAt,
                pendingSync = encrypted.pendingSync,
                deleted = encrypted.deleted,
            )
            syncTrigger.trigger()
            return plain.toDomain()
        }

        override suspend fun renameFolder(
            id: String,
            name: String,
        ) {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return
            val existing = libraryFolderDao.getFolderById(id) ?: return
            val now = clock.currentTimeMillis()
            val renamed =
                SensitiveEntityFieldEncryptors.encrypt(
                    existing.copy(name = trimmed, updatedAt = now, pendingSync = 1),
                    healer,
                )
            val rowsUpdated =
                libraryFolderDao.updateFolderName(
                    id = renamed.id,
                    name = renamed.name,
                    timestamp = renamed.updatedAt,
                )
            if (rowsUpdated > 0) {
                syncTrigger.trigger()
            }
        }

        override suspend fun deleteFolder(id: String) {
            val now = clock.currentTimeMillis()
            transactionProvider.runInTransaction {
                libraryItemMutationDao.clearFolderForItems(folderId = id, timestamp = now)
                libraryFolderDao.softDeleteById(id = id, timestamp = now)
            }
            syncTrigger.trigger()
        }
    }
