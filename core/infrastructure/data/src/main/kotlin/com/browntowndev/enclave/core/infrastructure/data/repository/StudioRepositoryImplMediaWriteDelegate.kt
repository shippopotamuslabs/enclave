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

// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class StudioRepositoryImplMediaWriteDelegate(
    private val libraryItemMutationDao: LibraryItemMutationDao,
    private val mediaStore: EncryptedMediaFileStore,
    private val context: Context,
    private val getMediaById: suspend (String) -> StudioMediaAsset?,
    private val localPath: (String) -> String,
    private val triggerSync: () -> Unit,
    private val ingestLibraryItem: IngestLibraryItemUseCase,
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

        val ingested =
            requireNotNull(
                ingestLibraryItem(
                    studioIngestRequest(
                        prompt = prompt,
                        mediaType = mediaType,
                        localUri = finalUri,
                        albumId = albumId,
                        createdAt = createdAt,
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
                prompt = asset.prompt,
                mediaType = asset.mediaType,
                localUri = asset.localUri,
                albumId = asset.albumId,
                createdAt = asset.createdAt,
                id = asset.id,
                preserveExistingSyncState = true,
            ),
        )
    }

    private fun studioIngestRequest(
        prompt: String,
        mediaType: String,
        localUri: String,
        albumId: String?,
        createdAt: Long?,
        id: String? = null,
        preserveExistingSyncState: Boolean = false,
    ): LibraryIngestRequest {
        val folderId = albumId.toPersistentAlbumId()
        return LibraryIngestRequest(
            id = id,
            title = prompt,
            mimeType = LibraryMimeResolver.mimeTypeForMediaType(mediaType),
            segment = LibrarySegment.MEDIA,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.STUDIO_MEDIA),
            localUri = localUri,
            folderId = folderId,
            prompt = prompt,
            mediaType = mediaType,
            createdAt = createdAt,
            preserveExistingSyncState = preserveExistingSyncState,
            clearFolder = folderId == null && id != null,
        )
    }

    suspend fun deleteMedia(id: String) {
        libraryItemMutationDao.softDeleteByIds(listOf(id))
        libraryItemStateDao.softDeleteStatesForItems(listOf(id), System.currentTimeMillis())
        triggerSync()
    }
}
