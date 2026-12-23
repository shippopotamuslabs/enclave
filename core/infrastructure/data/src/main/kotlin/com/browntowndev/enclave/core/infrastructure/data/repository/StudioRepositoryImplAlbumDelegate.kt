package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.core.infrastructure.data.local.StudioAlbumDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioAlbumEntity
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaDao
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import java.util.UUID

internal fun String?.toPersistentAlbumId(): String? = if (this == DEFAULT_GALLERY_ALBUM_ID) null else this

internal class StudioRepositoryImplAlbumDelegate(
    private val studioMediaDao: StudioMediaDao,
    private val studioAlbumDao: StudioAlbumDao,
    private val transactionProvider: TransactionProviderPort,
    private val healer: SensitivePersistenceSelfHealer,
    private val triggerSync: () -> Unit,
) {
    suspend fun createAlbum(name: String): String {
        val id =
            java.util.UUID
                .randomUUID()
                .toString()
        val plain = StudioAlbumEntity(id = id, name = name.trim(), pendingSync = 1)
        studioAlbumDao.insertAlbum(SensitiveEntityFieldEncryptors.encrypt(plain, healer))
        triggerSync()
        return id
    }

    suspend fun renameAlbum(
        id: String,
        name: String,
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        val existing = studioAlbumDao.getAlbumById(id) ?: return
        val renamed =
            SensitiveEntityFieldEncryptors.encrypt(
                existing.copy(name = trimmedName, pendingSync = 1, updatedAt = System.currentTimeMillis()),
                healer,
            )
        studioAlbumDao.upsertAlbum(
            id = renamed.id,
            name = renamed.name,
            pendingSync = renamed.pendingSync,
            updatedAt = renamed.updatedAt,
            deleted = renamed.deleted,
        )
        triggerSync()
    }

    suspend fun deleteAlbum(id: String) {
        transactionProvider.runInTransaction {
            studioMediaDao.reassignMediaToDefault(id)
            studioAlbumDao.softDeleteById(id)
        }
        triggerSync()
    }

    suspend fun moveMediaToAlbum(
        mediaIds: List<String>,
        albumId: String,
    ) {
        studioMediaDao.updateMediaAlbum(
            mediaIds = mediaIds,
            albumId = albumId.toPersistentAlbumId(),
        )
        triggerSync()
    }
}
