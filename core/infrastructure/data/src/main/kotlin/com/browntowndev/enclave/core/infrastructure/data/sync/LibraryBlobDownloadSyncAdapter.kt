package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import com.browntowndev.enclave.application.port.content.isBlobManifest
import com.browntowndev.enclave.application.port.sync.LibraryBlobDownloadSyncPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobLocation
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDownload
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

internal const val LIBRARY_FILES_DIR = "library_files"
internal const val LIBRARY_PREVIEWS_DIR = "library_previews"

/** [LibraryBlobDownloadSyncPort] adapter backed by Room, [EncryptedMediaFileStore], and field encryption. */
@Singleton
class LibraryBlobDownloadSyncAdapter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val libraryItemDao: LibraryItemDao,
        private val libraryItemSyncDao: LibraryItemSyncDao,
        private val mediaStore: EncryptedMediaFileStore,
        private val healer: SensitivePersistenceSelfHealer,
    ) : LibraryBlobDownloadSyncPort {
        override suspend fun pendingDownloads(): List<PendingLibraryBlobDownload> =
            libraryItemSyncDao
                .getAllBySyncStatus("UPLOADED")
                .map { decryptLibraryItem(healer, it) }
                .mapNotNull { item ->
                    val needsPrimary = !item.remoteUrl.isNullOrBlank() && !localLibraryFileExists(context, item.localUri)
                    val needsPreview = !item.remotePreviewUrl.isNullOrBlank() && !localLibraryFileExists(context, item.previewUri)
                    if (!needsPrimary && !needsPreview) {
                        null
                    } else {
                        PendingLibraryBlobDownload(
                            id = item.id,
                            sourceKind = parseLibrarySourceKind(item.sourceKind, item.id),
                            needsPrimaryBlob = needsPrimary,
                            needsPreviewBlob = needsPreview,
                            remoteUrl = item.remoteUrl,
                            remotePreviewUrl = item.remotePreviewUrl,
                        )
                    }
                }

        override suspend fun legacyBlobCandidateRows(): List<PendingLibraryBlobDownload> =
            libraryItemSyncDao
                .getAllBySyncStatus("UPLOADED")
                .map { decryptLibraryItem(healer, it) }
                .mapNotNull { item ->
                    // Non-manifest decrypted slots qualify regardless of
                    // local file presence: the rewrite converts cloud blobs
                    // even when bytes already landed locally.
                    val legacyPrimary = !item.remoteUrl.isNullOrBlank() && !isBlobManifest(item.remoteUrl)
                    val legacyPreview =
                        !item.remotePreviewUrl.isNullOrBlank() && !isBlobManifest(item.remotePreviewUrl)
                    if (!legacyPrimary && !legacyPreview) {
                        null
                    } else {
                        PendingLibraryBlobDownload(
                            id = item.id,
                            sourceKind = parseLibrarySourceKind(item.sourceKind, item.id),
                            needsPrimaryBlob = legacyPrimary,
                            needsPreviewBlob = legacyPreview,
                            remoteUrl = item.remoteUrl,
                            remotePreviewUrl = item.remotePreviewUrl,
                        )
                    }
                }

        override suspend fun materializeDownloadedFile(
            id: String,
            bytes: ByteArray,
        ) {
            val raw = libraryItemDao.getItemById(id) ?: return
            val plain = decryptLibraryItem(healer, raw)
            val sourceKind = parseLibrarySourceKind(plain.sourceKind, plain.id)
            val extension = LibraryFileExtensionResolver.extensionFor(plain.mimeType, plain.mediaType)
            val targetFile = resolveDownloadedFile(context, id, sourceKind, extension)
            val encryptedUri = writeEncryptedAndEncryptUri(id, "localUri", targetFile, bytes)
            libraryItemSyncDao.updateLocalUri(id, encryptedUri)
        }

        override suspend fun materializeDownloadedPreview(
            id: String,
            bytes: ByteArray,
        ) {
            libraryItemDao.getItemById(id) ?: return
            val targetFile = libraryPreviewFile(context.filesDir, id)
            val encryptedUri = writeEncryptedAndEncryptUri(id, "previewUri", targetFile, bytes)
            libraryItemSyncDao.updatePreviewUri(id, encryptedUri)
        }

        override fun primaryBlobLocation(
            userId: String,
            itemId: String,
            sourceKind: LibrarySourceKind,
        ): LibraryBlobLocation = LibraryCloudBlobPaths.primaryBlobLocation(userId, itemId, sourceKind)

        override fun previewBlobLocation(
            userId: String,
            itemId: String,
        ): LibraryBlobLocation = LibraryCloudBlobPaths.previewBlobLocation(userId, itemId)

        private suspend fun writeEncryptedAndEncryptUri(
            id: String,
            field: String,
            targetFile: File,
            bytes: ByteArray,
        ): String {
            withContext(Dispatchers.IO) {
                targetFile.parentFile?.mkdirs()
                mediaStore.writeEncryptedOrThrow(targetFile, bytes)
            }
            val plainUri = "file://${targetFile.absolutePath}"
            return encryptLibraryItemUrl(healer, id, field, plainUri) ?: plainUri
        }
    }

private fun resolveDownloadedFile(
    context: Context,
    id: String,
    sourceKind: LibrarySourceKind,
    extension: String,
): File =
    if (sourceKind == LibrarySourceKind.STUDIO_MEDIA) {
        File(context.filesDir, "studio_synced_$id.$extension")
    } else {
        File(File(context.filesDir, LIBRARY_FILES_DIR), "library_synced_$id.$extension")
    }
