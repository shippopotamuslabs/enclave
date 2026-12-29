package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryStateWriteRejectedException
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.application.usecase.library.GenerateLibraryPreviewUseCase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.library.toDomain
import com.browntowndev.enclave.core.infrastructure.data.mapper.library.toEntity
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.browntowndev.enclave.domain.model.library.LibraryPinTarget
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapLatest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryItemRepositoryImpl
    // ENC-943 (LongParameterList, 10 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val libraryItemDao: LibraryItemDao,
        private val libraryItemMutationDao: LibraryItemMutationDao,
        private val healer: SensitivePersistenceSelfHealer,
        private val readRepairSink: SensitiveRoomRepairSink,
        private val syncTrigger: CloudSyncTrigger,
        private val clock: Clock,
        private val generateLibraryPreview: GenerateLibraryPreviewUseCase,
        private val libraryItemStatePort: LibraryItemStatePort,
        private val libraryItemStateDao: LibraryItemStateDao,
        private val transactionProvider: TransactionProviderPort,
    ) : LibraryItemPort {
        override fun observeItems(segment: LibrarySegment): Flow<List<LibraryItem>> =
            libraryItemDao.observeItems(segment.name).mapDecrypting(healer, readRepairSink)

        override fun observeAllItems(): Flow<List<LibraryItem>> =
            libraryItemDao.observeItems(null).mapDecrypting(healer, readRepairSink)

        override fun observeItemsInFolder(
            segment: LibrarySegment,
            folderId: String?,
        ): Flow<List<LibraryItem>> =
            libraryItemDao.observeItemsInFolder(segment.name, folderId).mapDecrypting(healer, readRepairSink)

        override suspend fun getItemById(id: String): LibraryItem? =
            decryptSingleItem(libraryItemDao.getItemById(id), healer, readRepairSink)

        override suspend fun findBySessionAndContentHash(
            sessionId: String,
            contentHash: String,
        ): LibraryItem? =
            decryptSingleItem(libraryItemDao.findBySessionAndContentHash(sessionId, contentHash), healer, readRepairSink)

        override suspend fun upsertItem(
            item: LibraryItem,
            sidecarPreviewBytes: ByteArray?,
            state: LibraryItemState?,
        ): LibraryItem {
            val existing = libraryItemDao.getItemById(item.id)
            val now = clock.currentTimeMillis()
            val entity =
                item.toEntity(
                    stagingRemoteUrl = existing?.stagingRemoteUrl,
                    pendingSync = 1,
                    updatedAt = now,
                    deleted = false,
                )
            if (state != null) {
                // Atomic publish (ENC-1096): state row first, then the item
                // row, in one transaction; a stale state write skips the
                // item insert and rejects after the transaction commits.
                var rejected = false
                transactionProvider.runInTransaction {
                    if (writeStateRow(libraryItemStateDao, healer, state)) {
                        libraryItemDao.insertItem(SensitiveEntityFieldEncryptors.encrypt(entity, healer))
                    } else {
                        rejected = true
                    }
                }
                if (rejected) {
                    throw LibraryStateWriteRejectedException("state write for ${state.itemId} lost last-write-wins")
                }
            } else {
                libraryItemDao.insertItem(SensitiveEntityFieldEncryptors.encrypt(entity, healer))
            }
            // Ingest preview (ENC-1089): produce the preview asset/excerpt once,
            // then return the reloaded row so callers see the stored preview.
            generateLibraryPreview(entity.toDomain(), sidecarPreviewBytes)
            syncTrigger.trigger()
            return libraryItemDao.getItemById(item.id)?.let { decryptSingleItem(it, healer, readRepairSink) }
                ?: entity.toDomain()
        }

        override suspend fun moveItemsToFolder(
            itemIds: List<String>,
            folderId: String?,
        ) {
            if (itemIds.isEmpty()) return
            libraryItemMutationDao.updateFolderForItems(
                itemIds = itemIds,
                folderId = folderId,
                timestamp = clock.currentTimeMillis(),
            )
            syncTrigger.trigger()
        }

        override suspend fun setPinned(
            itemId: String,
            target: LibraryPinTarget,
            pinned: Boolean,
        ) {
            libraryItemMutationDao.setPinned(
                itemId = itemId,
                pinTarget = target.name,
                pinned = pinned,
                timestamp = clock.currentTimeMillis(),
            )
            syncTrigger.trigger()
        }

        override suspend fun recordItemOpened(
            itemId: String,
            openedAt: Long,
            chatId: com.browntowndev.enclave.domain.model.chat.ChatId?,
            messageId: com.browntowndev.enclave.domain.model.chat.MessageId?,
        ) {
            libraryItemMutationDao.updateLastOpenedAt(
                itemId = itemId,
                openedAt = openedAt,
                chatId = chatId,
                messageId = messageId,
                timestamp = clock.currentTimeMillis(),
            )
        }

        override suspend fun deleteItems(itemIds: List<String>) {
            if (itemIds.isEmpty()) return
            libraryItemMutationDao.softDeleteByIds(itemIds, clock.currentTimeMillis())
            // Living-document state dies with its item (ENC-1088).
            libraryItemStatePort.deleteStatesForItems(itemIds)
            syncTrigger.trigger()
        }
    }

@OptIn(ExperimentalCoroutinesApi::class)
private fun Flow<List<LibraryItemEntity>>.mapDecrypting(
    healer: SensitivePersistenceSelfHealer,
    readRepairSink: SensitiveRoomRepairSink,
): Flow<List<LibraryItem>> =
    mapLatest { entities ->
        val repairs = mutableListOf<SensitiveRoomReadRepair>()
        val out = entities.map { SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs).toDomain() }
        readRepairSink.apply(repairs)
        out
    }

private suspend fun decryptSingleItem(
    entity: LibraryItemEntity?,
    healer: SensitivePersistenceSelfHealer,
    readRepairSink: SensitiveRoomRepairSink,
): LibraryItem? {
    if (entity == null) return null
    val repairs = mutableListOf<SensitiveRoomReadRepair>()
    val out = SensitiveEntityFieldEncryptors.decrypt(entity, healer, repairs).toDomain()
    readRepairSink.apply(repairs)
    return out
}

private suspend fun writeStateRow(
    dao: LibraryItemStateDao,
    healer: SensitivePersistenceSelfHealer,
    state: LibraryItemState,
): Boolean {
    val entity =
        LibraryItemStateEntity(
            itemId = state.itemId,
            stateJson = state.stateJson,
            updatedAt = state.updatedAtMillis,
            pendingSync = 1,
            syncStatus = "LOCAL_ONLY",
            deleted = 0,
        )
    return dao.upsertStateIfNewer(SensitiveEntityFieldEncryptors.encrypt(entity, healer))
}

