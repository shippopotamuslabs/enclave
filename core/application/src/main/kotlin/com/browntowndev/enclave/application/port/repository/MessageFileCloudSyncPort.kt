package com.browntowndev.enclave.application.port.repository

/** One pending message-file upload row, with content/staging URL already decrypted by the adapter. */
data class PendingMessageFileUpload(
    val id: String,
    val content: String,
    val stagingRemoteUrl: String?,
    val hasRemoteUrl: Boolean,
)

/**
 * Message-file cloud-sync storage operations (ENC-522). Implementations
 * own DAO access and at-rest encryption; callers pass plain values.
 */
interface MessageFileCloudSyncPort {
    suspend fun pendingUploads(): List<PendingMessageFileUpload>

    suspend fun pendingDeletionIds(): List<String>

    suspend fun markFailed(id: String)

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
