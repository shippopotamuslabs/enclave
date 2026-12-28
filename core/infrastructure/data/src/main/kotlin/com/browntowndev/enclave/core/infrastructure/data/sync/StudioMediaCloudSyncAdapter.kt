package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import android.net.Uri
import com.browntowndev.enclave.application.port.repository.PendingStudioMediaUpload
import com.browntowndev.enclave.application.port.repository.StudioMediaCloudSyncPort
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** [StudioMediaCloudSyncPort] adapter backed by Room and local encryption. */
@Singleton
class StudioMediaCloudSyncAdapter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val libraryItemSyncDao: LibraryItemSyncDao,
        private val mediaStore: EncryptedMediaFileStore,
        private val healer: SensitivePersistenceSelfHealer,
    ) : StudioMediaCloudSyncPort {
        override suspend fun pendingUploads(): List<PendingStudioMediaUpload> {
            val pending =
                libraryItemSyncDao
                    .getBySyncStatus(syncStatus = "PENDING_UPLOAD", segment = "MEDIA", sourceKind = "STUDIO_MEDIA")
                    .map { decrypt(it) }
            val recovered =
                libraryItemSyncDao
                    .getBySyncStatus(syncStatus = "FAILED", segment = "MEDIA", sourceKind = "STUDIO_MEDIA")
                    .map { decrypt(it) }
                    .filter { hasLocalBytes(it.localUri) }
            return (pending + recovered).map { item ->
                PendingStudioMediaUpload(
                    id = item.id,
                    mediaUri = item.localUri,
                    stagingDownloadUrl = item.stagingRemoteUrl,
                )
            }
        }

        private fun decrypt(item: LibraryItemEntity): LibraryItemEntity = SensitiveEntityFieldEncryptors.decrypt(item, healer, null)

        private fun hasLocalBytes(mediaUri: String): Boolean =
            when {
                mediaUri.startsWith("content://") -> true
                mediaUri.startsWith("file://") -> File(mediaUri.removePrefix("file://")).exists()
                else -> File(mediaUri).exists()
            }

        override suspend fun pendingDeletionIds(): List<String> =
            libraryItemSyncDao
                .getPendingDeletions(segment = "MEDIA", sourceKind = "STUDIO_MEDIA")
                .map { it.id }

        override suspend fun readLocalMediaBytes(mediaUri: String): ByteArray? =
            if (mediaUri.startsWith("content://")) {
                val androidUri = Uri.parse(mediaUri)
                context.contentResolver.openInputStream(androidUri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Unable to open content stream for $mediaUri")
            } else {
                val localFile = File(mediaUri.replace("file://", ""))
                if (!localFile.exists()) {
                    null
                } else {
                    mediaStore.readDecryptedOrNull(localFile)
                        ?: throw IllegalStateException("Local file not found for $mediaUri")
                }
            }

        override suspend fun markUploadFailed(id: String) {
            libraryItemSyncDao.markUploadFailed(id)
        }

        override suspend fun updateStagingUrl(
            id: String,
            plainUrl: String,
        ) {
            val encrypted =
                LibraryLegacyAadRegistry.encryptField(
                    healer = healer,
                    binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "stagingRemoteUrl", id),
                    value = plainUrl,
                )
            libraryItemSyncDao.updateStagingUrl(id, encrypted)
        }

        override suspend fun markUploaded(
            id: String,
            plainRemoteUrl: String,
        ) {
            val encrypted =
                LibraryLegacyAadRegistry.encryptField(
                    healer = healer,
                    binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "remoteUrl", id),
                    value = plainRemoteUrl,
                ) ?: plainRemoteUrl
            libraryItemSyncDao.markUploaded(id, encrypted)
        }

        override suspend fun markCloudDeleted(id: String) {
            libraryItemSyncDao.markCloudDeleted(id)
        }
    }
