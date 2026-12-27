package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import android.net.Uri
import com.browntowndev.enclave.application.port.repository.LibraryCloudSyncPort
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobDeletion
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobUpload
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

internal const val LIBRARY_FILES_DIR = "library_files"
internal const val LIBRARY_PREVIEWS_DIR = "library_previews"

/** [LibraryCloudSyncPort] adapter backed by Room, [EncryptedMediaFileStore], and field encryption (ENC-1087). */
// ENC-943 (TooManyFunctions, 11 functions): Adapter mirrors LibraryCloudSyncPort contract.
@Suppress("TooManyFunctions")
@Singleton
class LibraryCloudSyncAdapter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val libraryItemDao: LibraryItemDao,
        private val libraryItemSyncDao: LibraryItemSyncDao,
        private val mediaStore: EncryptedMediaFileStore,
        private val healer: SensitivePersistenceSelfHealer,
    ) : LibraryCloudSyncPort {
        override suspend fun pendingUploads(): List<PendingLibraryBlobUpload> {
            val pending = libraryItemSyncDao.getAllBySyncStatus("PENDING_UPLOAD").map(::decrypt)
            val recovered =
                libraryItemSyncDao
                    .getAllBySyncStatus("FAILED")
                    .map(::decrypt)
                    .filter { localFileExists(context, it.localUri) }
            val previewOnly =
                libraryItemSyncDao
                    .getUploadedWithPreviewMissingRemote()
                    .map(::decrypt)
                    .filter {
                        val previewUri = it.previewUri
                        !previewUri.isNullOrBlank() && localFileExists(context, previewUri) && it.remotePreviewUrl.isNullOrBlank()
                    }
            return (pending + recovered + previewOnly)
                .distinctBy { it.id }
                .map { item ->
                    PendingLibraryBlobUpload(
                        id = item.id,
                        sourceKind = item.sourceKind.toSourceKindOrDefault(),
                        localUri = item.localUri,
                        previewUri = item.previewUri,
                        remoteUrl = item.remoteUrl,
                        remotePreviewUrl = item.remotePreviewUrl,
                        stagingDownloadUrl = item.stagingRemoteUrl,
                    )
                }
        }

        override suspend fun pendingDeletions(): List<PendingLibraryBlobDeletion> =
            libraryItemSyncDao
                .getAllPendingDeletions()
                .map(::decrypt)
                .map { item ->
                    PendingLibraryBlobDeletion(
                        id = item.id,
                        sourceKind = item.sourceKind.toSourceKindOrDefault(),
                        hasRemotePreview = !item.remotePreviewUrl.isNullOrBlank(),
                    )
                }

        override suspend fun pendingDownloads(): List<PendingLibraryBlobDownload> =
            libraryItemSyncDao
                .getAllBySyncStatus("UPLOADED")
                .map(::decrypt)
                .mapNotNull { item ->
                    val needsPrimary = !item.remoteUrl.isNullOrBlank() && !localFileExists(context, item.localUri)
                    val needsPreview = !item.remotePreviewUrl.isNullOrBlank() && !localFileExists(context, item.previewUri)
                    if (!needsPrimary && !needsPreview) {
                        null
                    } else {
                        PendingLibraryBlobDownload(
                            id = item.id,
                            sourceKind = item.sourceKind.toSourceKindOrDefault(),
                            mimeType = item.mimeType,
                            mediaType = item.mediaType,
                            needsPrimaryBlob = needsPrimary,
                            needsPreviewBlob = needsPreview,
                        )
                    }
                }

        override suspend fun readLocalFileBytes(uri: String): ByteArray? =
            if (uri.startsWith("content://")) {
                val androidUri = Uri.parse(uri)
                context.contentResolver.openInputStream(androidUri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Unable to open content stream for $uri")
            } else {
                val localFile = File(uri.removePrefix("file://"))
                if (!localFile.exists()) {
                    null
                } else {
                    mediaStore.readDecryptedOrNull(localFile)
                        ?: throw IllegalStateException("Local file not found for $uri")
                }
            }

        override suspend fun markUploadFailed(id: String) {
            libraryItemSyncDao.markUploadFailed(id)
        }

        override suspend fun updateStagingUrl(
            id: String,
            plainUrl: String,
        ) {
            libraryItemSyncDao.updateStagingUrl(id, encryptUrl(id, "stagingRemoteUrl", plainUrl))
        }

        override suspend fun markUploaded(
            id: String,
            plainRemoteUrl: String,
            plainRemotePreviewUrl: String?,
        ) {
            val encRemote = encryptUrl(id, "remoteUrl", plainRemoteUrl) ?: plainRemoteUrl
            val encPreview = plainRemotePreviewUrl?.let { encryptUrl(id, "remotePreviewUrl", it) ?: it }
            libraryItemSyncDao.markUploaded(id = id, remoteUrl = encRemote, remotePreviewUrl = encPreview)
        }

        override suspend fun markPreviewUploaded(
            id: String,
            plainRemotePreviewUrl: String,
        ) {
            val encPreview = encryptUrl(id, "remotePreviewUrl", plainRemotePreviewUrl) ?: plainRemotePreviewUrl
            libraryItemSyncDao.markPreviewUploaded(id = id, remotePreviewUrl = encPreview)
        }

        override suspend fun markCloudDeleted(id: String) {
            libraryItemSyncDao.markCloudDeleted(id)
        }

        override suspend fun materializeDownloadedFile(
            id: String,
            bytes: ByteArray,
        ) {
            val raw = libraryItemDao.getItemById(id) ?: return
            val plain = decrypt(raw)
            val sourceKind = plain.sourceKind.toSourceKindOrDefault()
            val extension = LibraryMimeResolver.extensionFor(plain.mimeType, plain.mediaType)
            val targetFile = resolveDownloadedFile(context, id, sourceKind, extension)
            withContext(Dispatchers.IO) {
                targetFile.parentFile?.mkdirs()
                mediaStore.writeEncryptedOrThrow(targetFile, bytes)
            }
            val encryptedUri = encryptUrl(id, "localUri", "file://${targetFile.absolutePath}") ?: "file://${targetFile.absolutePath}"
            libraryItemSyncDao.updateLocalUri(id, encryptedUri)
        }

        override suspend fun materializeDownloadedPreview(
            id: String,
            bytes: ByteArray,
        ) {
            val targetFile = File(File(context.filesDir, LIBRARY_PREVIEWS_DIR), "library_preview_$id.png")
            withContext(Dispatchers.IO) {
                targetFile.parentFile?.mkdirs()
                mediaStore.writeEncryptedOrThrow(targetFile, bytes)
            }
            val encryptedUri = encryptUrl(id, "previewUri", "file://${targetFile.absolutePath}") ?: "file://${targetFile.absolutePath}"
            libraryItemSyncDao.updatePreviewUri(id, encryptedUri)
        }

        private fun decrypt(item: LibraryItemEntity): LibraryItemEntity = SensitiveEntityFieldEncryptors.decrypt(item, healer, null)

        private fun encryptUrl(
            id: String,
            field: String,
            value: String,
        ): String? =
            LibraryLegacyAadRegistry.encryptField(
                healer = healer,
                binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, field, id),
                value = value,
            )
    }

private fun String.toSourceKindOrDefault(): LibrarySourceKind =
    runCatching { LibrarySourceKind.valueOf(this) }.getOrDefault(LibrarySourceKind.STUDIO_MEDIA)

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

private fun localFileExists(
    context: Context,
    uri: String?,
): Boolean {
    if (uri.isNullOrBlank()) return false
    if (uri.startsWith("content://")) {
        return runCatching {
            context.contentResolver.openInputStream(Uri.parse(uri))?.use { true } ?: false
        }.getOrDefault(false)
    }
    val path = uri.removePrefix("file://")
    if (path.isBlank() || path.startsWith("http")) return false
    return File(path).exists()
}
