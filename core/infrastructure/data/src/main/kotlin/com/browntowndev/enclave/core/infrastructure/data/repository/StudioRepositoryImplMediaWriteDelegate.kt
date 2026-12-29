package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.usecase.library.GenerateLibraryPreviewUseCase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.library.toDomain
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.sync.LibraryFileExtensionResolver
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class StudioRepositoryImplMediaWriteDelegate(
    private val libraryItemDao: LibraryItemDao,
    private val libraryItemMutationDao: LibraryItemMutationDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val mediaStore: EncryptedMediaFileStore,
    private val context: Context,
    private val getMediaById: suspend (String) -> StudioMediaAsset?,
    private val localPath: (String) -> String,
    private val triggerSync: () -> Unit,
    private val generateLibraryPreview: GenerateLibraryPreviewUseCase,
    private val libraryItemStateDao: LibraryItemStateDao,
) {
    suspend fun saveMedia(
        localUri: String,
        prompt: String,
        mediaType: String,
        albumId: String?,
        createdAt: Long?,
    ): StudioMediaAsset {
        val finalUri =
            withContext(Dispatchers.IO) {
                if (localUri.startsWith("file://")) {
                    val file = File(localPath(localUri))
                    if (file.exists() && file.absolutePath.contains(context.cacheDir.path)) {
                        val destinationFile = File(context.filesDir, file.name)
                        mediaStore.copyToEncryptedDestination(file, destinationFile)
                        file.delete()
                        "file://${destinationFile.absolutePath}"
                    } else {
                        localUri
                    }
                } else {
                    localUri
                }
            }

        val newId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val plain =
            LibraryItemEntity(
                id = newId,
                title = prompt,
                mimeType = LibraryMimeResolver.mimeTypeForMediaType(mediaType),
                segment = "MEDIA",
                folderId = albumId.toPersistentAlbumId(),
                createdAt = createdAt ?: now,
                modifiedAt = now,
                sourceKind = "STUDIO_MEDIA",
                syncStatus = "PENDING_UPLOAD",
                localUri = finalUri,
                prompt = prompt,
                mediaType = mediaType,
                pendingSync = 1,
                updatedAt = now,
            )
        libraryItemDao.insertItem(SensitiveEntityFieldEncryptors.encrypt(plain, healer))
        generatePreviewFor(newId)
        triggerSync()
        return requireNotNull(getMediaById(newId)) {
            "Inserted media $newId could not be reloaded"
        }
    }

    /** Ingest preview (ENC-1089) for a just-written media row; best-effort. */
    private suspend fun generatePreviewFor(itemId: String) {
        generateLibraryPreviewForItemId(
            dao = libraryItemDao,
            healer = healer,
            generatePreview = generateLibraryPreview,
            itemId = itemId,
        )
    }

    suspend fun saveMedia(
        bytes: ByteArray,
        prompt: String,
        mediaType: String,
        albumId: String?,
        createdAt: Long?,
    ): StudioMediaAsset =
        withContext(Dispatchers.IO) {
            val extension = LibraryFileExtensionResolver.extensionFor(LibraryMimeResolver.mimeTypeForMediaType(mediaType), mediaType)
            val fileName = "studio_${UUID.randomUUID()}.$extension"
            val file = File(context.filesDir, fileName)
            mediaStore.writeEncryptedOrThrow(file, bytes)

            val persistedUri = "file://${file.absolutePath}"
            saveMedia(persistedUri, prompt, mediaType, albumId, createdAt)
        }

    suspend fun updateMedia(asset: StudioMediaAsset) {
        val existing = libraryItemDao.getItemById(asset.id)
        val now = System.currentTimeMillis()
        val plain =
            LibraryItemEntity(
                id = asset.id,
                title = asset.prompt,
                mimeType = LibraryMimeResolver.mimeTypeForMediaType(asset.mediaType),
                sizeBytes = existing?.sizeBytes ?: 0L,
                contentHash = existing?.contentHash,
                segment = "MEDIA",
                folderId = asset.albumId.toPersistentAlbumId(),
                pinnedInLibrary = existing?.pinnedInLibrary ?: false,
                pinnedToHistory = existing?.pinnedToHistory ?: false,
                createdAt = asset.createdAt,
                modifiedAt = now,
                lastOpenedAt = existing?.lastOpenedAt,
                sourceKind = "STUDIO_MEDIA",
                syncStatus = existing?.syncStatus ?: "PENDING_UPLOAD",
                localUri = asset.localUri,
                previewUri = existing?.previewUri,
                remoteUrl = existing?.remoteUrl,
                remotePreviewUrl = existing?.remotePreviewUrl,
                stagingRemoteUrl = existing?.stagingRemoteUrl,
                prompt = asset.prompt,
                mediaType = asset.mediaType,
                pendingSync = 1,
                updatedAt = now,
            )
        libraryItemDao.insertItem(SensitiveEntityFieldEncryptors.encrypt(plain, healer))
        generatePreviewFor(asset.id)
        triggerSync()
    }

    suspend fun deleteMedia(id: String) {
        libraryItemMutationDao.softDeleteByIds(listOf(id))
        libraryItemStateDao.softDeleteStatesForItems(listOf(id), System.currentTimeMillis())
        triggerSync()
    }
}
