package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryCloudSyncPort
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobDeletion
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobUpload

/** Handwritten in-memory fake for [LibraryCloudSyncPort] (ENC-1087). */
// ENC-943 (TooManyFunctions, 11 functions): Test fake mirrors the port contract it substitutes.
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

    override suspend fun pendingUploads(): List<PendingLibraryBlobUpload> = pendingUploadsList

    override suspend fun pendingDeletions(): List<PendingLibraryBlobDeletion> = pendingDeletionsList

    override suspend fun pendingDownloads(): List<PendingLibraryBlobDownload> {
        pendingDownloadsCallCount++
        return pendingDownloadsList
    }

    override suspend fun readLocalFileBytes(uri: String): ByteArray? = localFiles[uri]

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
        materializedFiles[id] = bytes
    }

    override suspend fun materializeDownloadedPreview(
        id: String,
        bytes: ByteArray,
    ) {
        materializedPreviews[id] = bytes
    }
}
