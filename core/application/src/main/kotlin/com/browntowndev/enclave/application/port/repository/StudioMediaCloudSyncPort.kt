package com.browntowndev.enclave.application.port.repository

/** One pending studio-media upload row, with staging URL already decrypted by the adapter. */
data class PendingStudioMediaUpload(
    val id: String,
    val mediaUri: String,
    val stagingDownloadUrl: String?,
)

/**
 * Studio-media cloud-sync storage operations (ENC-522). Implementations
 * own DAO access and at-rest URL encryption; callers pass plain URLs.
 */
interface StudioMediaCloudSyncPort {
    suspend fun pendingUploads(): List<PendingStudioMediaUpload>

    suspend fun pendingDeletionIds(): List<String>

    /** Reads decrypted local bytes, or null when the local file is missing. */
    suspend fun readLocalMediaBytes(mediaUri: String): ByteArray?

    suspend fun markUploadFailed(id: String)

    suspend fun updateStagingUrl(
        id: String,
        plainUrl: String,
    )

    suspend fun markUploaded(
        id: String,
        plainRemoteUrl: String,
    )

    suspend fun markCloudDeleted(id: String)
}
