package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import com.browntowndev.enclave.application.port.sync.LibraryBlobLocation
import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDeletion
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobUpload
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.readEncryptedLocalUriBytes
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** [LibraryBlobUploadSyncPort] adapter backed by Room, [EncryptedMediaFileStore], and field encryption. */
@Singleton
class LibraryBlobUploadSyncAdapter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val libraryItemSyncDao: LibraryItemSyncDao,
        private val mediaStore: EncryptedMediaFileStore,
        private val healer: SensitivePersistenceSelfHealer,
    ) : LibraryBlobUploadSyncPort {
        override suspend fun pendingUploads(): List<PendingLibraryBlobUpload> {
            val pending =
                libraryItemSyncDao.getAllBySyncStatus("PENDING_UPLOAD").map { decryptLibraryItem(healer, it) }
            val recovered =
                libraryItemSyncDao
                    .getAllBySyncStatus("FAILED")
                    .map { decryptLibraryItem(healer, it) }
                    .filter { localLibraryFileExists(context, it.localUri) }
            val previewOnly =
                libraryItemSyncDao
                    .getUploadedWithPreviewMissingRemote()
                    .map { decryptLibraryItem(healer, it) }
                    .filter {
                        val previewUri = it.previewUri
                        !previewUri.isNullOrBlank() && localLibraryFileExists(context, previewUri) && it.remotePreviewUrl.isNullOrBlank()
                    }
            return (pending + recovered + previewOnly)
                .distinctBy { it.id }
                .map { item ->
                    PendingLibraryBlobUpload(
                        id = item.id,
                        sourceKind = parseLibrarySourceKind(item.sourceKind, item.id),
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
                .map { decryptLibraryItem(healer, it) }
                .map { item ->
                    PendingLibraryBlobDeletion(
                        id = item.id,
                        sourceKind = parseLibrarySourceKind(item.sourceKind, item.id),
                        hasRemotePreview = !item.remotePreviewUrl.isNullOrBlank(),
                    )
                }

        override suspend fun readLocalFileBytes(uri: String): ByteArray? =
            readEncryptedLocalUriBytes(context, mediaStore, uri, throwOnUnreadable = true)

        override suspend fun markUploadFailed(id: String) {
            libraryItemSyncDao.markUploadFailed(id)
        }

        override suspend fun updateStagingUrl(
            id: String,
            plainUrl: String,
        ) {
            libraryItemSyncDao.updateStagingUrl(id, encryptLibraryItemUrl(healer, id, "stagingRemoteUrl", plainUrl))
        }

        override suspend fun markUploaded(
            id: String,
            plainRemoteUrl: String,
            plainRemotePreviewUrl: String?,
        ) {
            val encRemote = encryptLibraryItemUrl(healer, id, "remoteUrl", plainRemoteUrl) ?: plainRemoteUrl
            val encPreview = plainRemotePreviewUrl?.let { encryptLibraryItemUrl(healer, id, "remotePreviewUrl", it) ?: it }
            libraryItemSyncDao.markUploaded(id = id, remoteUrl = encRemote, remotePreviewUrl = encPreview)
        }

        override suspend fun markPreviewUploaded(
            id: String,
            plainRemotePreviewUrl: String,
        ) {
            val encPreview = encryptLibraryItemUrl(healer, id, "remotePreviewUrl", plainRemotePreviewUrl) ?: plainRemotePreviewUrl
            libraryItemSyncDao.markPreviewUploaded(id = id, remotePreviewUrl = encPreview)
        }

        override suspend fun markCloudDeleted(id: String) {
            libraryItemSyncDao.markCloudDeleted(id)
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
    }
