package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import java.util.UUID

internal fun String?.toPersistentAlbumId(): String? = if (this == DEFAULT_GALLERY_ALBUM_ID) null else this

internal class StudioRepositoryImplAlbumDelegate(
    private val libraryItemMutationDao: LibraryItemMutationDao,
    private val libraryFolderDao: LibraryFolderDao,
    private val transactionProvider: TransactionProviderPort,
    private val healer: SensitivePersistenceSelfHealer,
    private val triggerSync: () -> Unit,
) {
    suspend fun createAlbum(name: String): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val plain =
            LibraryFolderEntity(
                id = id,
                name = name.trim(),
                segment = "MEDIA",
                createdAt = now,
                updatedAt = now,
                pendingSync = 1,
            )
        libraryFolderDao.insertFolder(SensitiveEntityFieldEncryptors.encrypt(plain, healer))
        triggerSync()
        return id
    }

    suspend fun renameAlbum(
        id: String,
        name: String,
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        val existing = libraryFolderDao.getFolderById(id) ?: return
        val renamed =
            SensitiveEntityFieldEncryptors.encrypt(
                existing.copy(name = trimmedName, pendingSync = 1, updatedAt = System.currentTimeMillis()),
                healer,
            )
        libraryFolderDao.upsertFolder(
            id = renamed.id,
            name = renamed.name,
            segment = renamed.segment,
            createdAt = renamed.createdAt,
            updatedAt = renamed.updatedAt,
            pendingSync = renamed.pendingSync,
            deleted = renamed.deleted,
        )
        triggerSync()
    }

    suspend fun deleteAlbum(id: String) {
        transactionProvider.runInTransaction {
            libraryItemMutationDao.clearFolderForItems(id)
            libraryFolderDao.softDeleteById(id)
        }
        triggerSync()
    }

    suspend fun moveMediaToAlbum(
        mediaIds: List<String>,
        albumId: String,
    ) {
        libraryItemMutationDao.updateFolderForItems(
            itemIds = mediaIds,
            folderId = albumId.toPersistentAlbumId(),
        )
        triggerSync()
    }
}
