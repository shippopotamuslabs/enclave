package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.sync.LibraryBlobLocation
import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDeletion
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobUpload
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.security.VaultAadContexts

/** Handwritten in-memory fake for [LibraryBlobUploadSyncPort] with seed, failure, and reset controls. */
class FakeLibraryBlobUploadSyncPort : LibraryBlobUploadSyncPort {
    var pendingUploadsList: List<PendingLibraryBlobUpload> = emptyList()
    var pendingDeletionsList: List<PendingLibraryBlobDeletion> = emptyList()
    val localFiles: MutableMap<String, ByteArray> = mutableMapOf()
    val failedUploadIds: MutableList<String> = mutableListOf()
    val stagingUrls: MutableMap<String, String> = mutableMapOf()
    val uploadedPrimaryUrls: MutableMap<String, String> = mutableMapOf()
    val uploadedPreviewUrls: MutableMap<String, String> = mutableMapOf()
    val cloudDeletedIds: MutableList<String> = mutableListOf()

    var pendingUploadsFailure: Throwable? = null
    var readLocalFileBytesFailure: Throwable? = null
    var onAfterMarkUploaded: ((String) -> Unit)? = null

    override suspend fun pendingUploads(): List<PendingLibraryBlobUpload> {
        pendingUploadsFailure?.let { throw it }
        return pendingUploadsList
    }

    override suspend fun pendingDeletions(): List<PendingLibraryBlobDeletion> = pendingDeletionsList

    override suspend fun readLocalFileBytes(uri: String): ByteArray? {
        readLocalFileBytesFailure?.let { throw it }
        return localFiles[uri]
    }

    override suspend fun markUploadFailed(id: String) {
        failedUploadIds += id
    }

    override suspend fun updateStagingUrl(
        id: String,
        plainUrl: String,
    ) {
        stagingUrls[id] = plainUrl
    }

    override suspend fun markUploaded(
        id: String,
        plainRemoteUrl: String,
        plainRemotePreviewUrl: String?,
    ) {
        uploadedPrimaryUrls[id] = plainRemoteUrl
        if (plainRemotePreviewUrl != null) {
            uploadedPreviewUrls[id] = plainRemotePreviewUrl
        }
        onAfterMarkUploaded?.invoke(id)
    }

    override suspend fun markPreviewUploaded(
        id: String,
        plainRemotePreviewUrl: String,
    ) {
        uploadedPreviewUrls[id] = plainRemotePreviewUrl
    }

    override suspend fun markCloudDeleted(id: String) {
        cloudDeletedIds += id
    }

    override fun primaryBlobLocation(
        userId: String,
        itemId: String,
        sourceKind: LibrarySourceKind,
    ): LibraryBlobLocation {
        val path =
            when (sourceKind) {
                LibrarySourceKind.STUDIO_MEDIA -> "users/$userId/media/$itemId"
                LibrarySourceKind.DOCGEN, LibrarySourceKind.CAC -> "users/$userId/library/$itemId"
            }
        val aadOwner =
            when (sourceKind) {
                LibrarySourceKind.STUDIO_MEDIA -> "StudioMediaEntity"
                LibrarySourceKind.DOCGEN, LibrarySourceKind.CAC -> "LibraryItemEntity"
            }
        return LibraryBlobLocation(path, VaultAadContexts.cloudBlob(aadOwner, itemId))
    }

    override fun previewBlobLocation(
        userId: String,
        itemId: String,
    ): LibraryBlobLocation =
        LibraryBlobLocation(
            "users/$userId/library/$itemId/preview",
            VaultAadContexts.cloudBlob("LibraryItemPreview", itemId),
        )
}
