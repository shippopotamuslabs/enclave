package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryCloudSyncPort
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobDeletion
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobUpload

/** Handwritten in-memory fake for [LibraryCloudSyncPort] with seed, failure, and reset controls. */
// ENC-943 (TooManyFunctions, 12 functions): Test fake mirrors the port contract it substitutes plus reset control.
@Suppress("TooManyFunctions")
class FakeLibraryCloudSyncPort : LibraryCloudSyncPort {
    var pendingUploadsList: List<PendingLibraryBlobUpload> = emptyList()
    var pendingDeletionsList: List<PendingLibraryBlobDeletion> = emptyList()
    var pendingDownloadsList: List<PendingLibraryBlobDownload> = emptyList()
    val localFiles: MutableMap<String, ByteArray> = mutableMapOf()
    val failedUploadIds: MutableList<String> = mutableListOf()
    val stagingUrls: MutableMap<String, String> = mutableMapOf()
    val uploadedPrimaryUrls: MutableMap<String, String> = mutableMapOf()
    val uploadedPreviewUrls: MutableMap<String, String> = mutableMapOf()
    val cloudDeletedIds: MutableList<String> = mutableListOf()
    val materializedFiles: MutableMap<String, ByteArray> = mutableMapOf()
    val materializedPreviews: MutableMap<String, ByteArray> = mutableMapOf()
    var pendingDownloadsCallCount: Int = 0
        private set

    var pendingUploadsFailure: Throwable? = null
    var readLocalFileBytesFailure: Throwable? = null
    var materializeDownloadedFileFailure: Throwable? = null
    var materializeDownloadedPreviewFailure: Throwable? = null
    var onAfterMarkUploaded: ((String) -> Unit)? = null

    override suspend fun pendingUploads(): List<PendingLibraryBlobUpload> {
        pendingUploadsFailure?.let { throw it }
        return pendingUploadsList
    }

    override suspend fun pendingDeletions(): List<PendingLibraryBlobDeletion> = pendingDeletionsList

    override suspend fun pendingDownloads(): List<PendingLibraryBlobDownload> {
        pendingDownloadsCallCount++
        return pendingDownloadsList
    }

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

    override suspend fun materializeDownloadedFile(
        id: String,
        bytes: ByteArray,
    ) {
        materializeDownloadedFileFailure?.let { throw it }
        materializedFiles[id] = bytes
    }

    override suspend fun materializeDownloadedPreview(
        id: String,
        bytes: ByteArray,
    ) {
        materializeDownloadedPreviewFailure?.let { throw it }
        materializedPreviews[id] = bytes
    }

    fun clear() {
        pendingUploadsList = emptyList()
        pendingDeletionsList = emptyList()
        pendingDownloadsList = emptyList()
        localFiles.clear()
        failedUploadIds.clear()
        stagingUrls.clear()
        uploadedPrimaryUrls.clear()
        uploadedPreviewUrls.clear()
        cloudDeletedIds.clear()
        materializedFiles.clear()
        materializedPreviews.clear()
        pendingDownloadsCallCount = 0
        pendingUploadsFailure = null
        readLocalFileBytesFailure = null
        materializeDownloadedFileFailure = null
        materializeDownloadedPreviewFailure = null
        onAfterMarkUploaded = null
    }
}
