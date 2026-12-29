package com.browntowndev.enclave.application.port.sync

import com.browntowndev.enclave.domain.model.library.LibrarySourceKind

/**
 * Upload-side `LibraryItem` cloud-blob operations.
 * Implementations own DAO access, at-rest URI/URL encryption, local file I/O,
 * and cloud path/AAD construction; callers pass plain URLs and decrypted byte arrays.
 */
interface LibraryBlobUploadSyncPort {
    suspend fun pendingUploads(): List<PendingLibraryBlobUpload>

    suspend fun pendingDeletions(): List<PendingLibraryBlobDeletion>

    /** Reads decrypted local bytes, or null when the local file is missing. */
    suspend fun readLocalFileBytes(uri: String): ByteArray?

    suspend fun markUploadFailed(id: String)

    suspend fun updateStagingUrl(
        id: String,
        plainUrl: String,
    )

    suspend fun markUploaded(
        id: String,
        plainRemoteUrl: String,
        plainRemotePreviewUrl: String? = null,
    )

    suspend fun markPreviewUploaded(
        id: String,
        plainRemotePreviewUrl: String,
    )

    suspend fun markCloudDeleted(id: String)

    fun primaryBlobLocation(
        userId: String,
        itemId: String,
        sourceKind: LibrarySourceKind,
    ): LibraryBlobLocation

    fun previewBlobLocation(
        userId: String,
        itemId: String,
    ): LibraryBlobLocation
}
