package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase
import com.browntowndev.enclave.application.usecase.library.LibraryIngestRequest
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.sync.LibraryFileExtensionResolver
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Persistence dependencies for [StudioRepositoryImplMediaWriteDelegate]
 * (ENC-1064): plain holder (no Hilt); the delegate is constructed only
 * at its call site in `StudioRepositoryImpl`.
 */
internal class StudioMediaWritePersistenceDeps(
    val libraryItemMutationDao: LibraryItemMutationDao,
    val libraryItemStateDao: LibraryItemStateDao,
    val mediaStore: EncryptedMediaFileStore,
    val context: Context,
)

/** Operation dependencies for [StudioRepositoryImplMediaWriteDelegate] (ENC-1064; same plain-holder pattern as [StudioMediaWritePersistenceDeps]). */
internal class StudioMediaWriteOperationsDeps(
    val getMediaById: suspend (String) -> StudioMediaAsset?,
    val localPath: (String) -> String,
    val triggerSync: () -> Unit,
    val ingestLibraryItem: IngestLibraryItemUseCase,
)

internal class StudioRepositoryImplMediaWriteDelegate(
    private val persistence: StudioMediaWritePersistenceDeps,
    private val operations: StudioMediaWriteOperationsDeps,
) {
    private val libraryItemMutationDao: LibraryItemMutationDao get() = persistence.libraryItemMutationDao
    private val libraryItemStateDao: LibraryItemStateDao get() = persistence.libraryItemStateDao
    private val mediaStore: EncryptedMediaFileStore get() = persistence.mediaStore
    private val context: Context get() = persistence.context
    private val getMediaById: suspend (String) -> StudioMediaAsset? get() = operations.getMediaById
    private val localPath: (String) -> String get() = operations.localPath
    private val triggerSync: () -> Unit get() = operations.triggerSync
    private val ingestLibraryItem: IngestLibraryItemUseCase get() = operations.ingestLibraryItem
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

        val ingested =
            requireNotNull(
                ingestLibraryItem(
                    studioIngestRequest(
                        StudioIngestInputs(
                            prompt = prompt,
                            mediaType = mediaType,
                            localUri = finalUri,
                            albumId = albumId,
                            createdAt = createdAt,
                        ),
                    ),
                ),
            ) { "Studio media ingest returned no item" }
        return requireNotNull(getMediaById(ingested.id)) {
            "Inserted media ${ingested.id} could not be reloaded"
        }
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
        ingestLibraryItem(
            studioIngestRequest(
                StudioIngestInputs(
                    prompt = asset.prompt,
                    mediaType = asset.mediaType,
                    localUri = asset.localUri,
                    albumId = asset.albumId,
                    createdAt = asset.createdAt,
                ),
                ExistingMediaUpdate(id = asset.id, preserveExistingSyncState = true),
            ),
        )
    }

    private class StudioIngestInputs(
        val prompt: String,
        val mediaType: String,
        val localUri: String,
        val albumId: String?,
        val createdAt: Long?,
    )

    private class ExistingMediaUpdate(
        val id: String?,
        val preserveExistingSyncState: Boolean,
    )

    private fun studioIngestRequest(
        inputs: StudioIngestInputs,
        existing: ExistingMediaUpdate = ExistingMediaUpdate(id = null, preserveExistingSyncState = false),
    ): LibraryIngestRequest {
        val folderId = inputs.albumId.toPersistentAlbumId()
        return LibraryIngestRequest(
            id = existing.id,
            title = inputs.prompt,
            mimeType = LibraryMimeResolver.mimeTypeForMediaType(inputs.mediaType),
            segment = LibrarySegment.MEDIA,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.STUDIO_MEDIA),
            localUri = inputs.localUri,
            folderId = folderId,
            prompt = inputs.prompt,
            mediaType = inputs.mediaType,
            createdAt = inputs.createdAt,
            preserveExistingSyncState = existing.preserveExistingSyncState,
            clearFolder = folderId == null && existing.id != null,
        )
    }

    suspend fun deleteMedia(id: String) {
        libraryItemMutationDao.softDeleteByIds(listOf(id))
        libraryItemStateDao.softDeleteStatesForItems(listOf(id), System.currentTimeMillis())
        triggerSync()
    }
}
