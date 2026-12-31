package com.browntowndev.enclave.application.port.repository

/**
 * One pending message-file upload row, with content/staging/remote URL already decrypted by the adapter.
 * [remoteUrl] is the decrypted metadata-slot value: a chunked-blob manifest
 * (ENC-1388) or a legacy Firebase Storage URL, when present.
 */
data class PendingMessageFileUpload(
    val id: String,
    val content: String,
    val stagingRemoteUrl: String?,
    val hasRemoteUrl: Boolean,
    val remoteUrl: String? = null,
)

/**
 * Message-file cloud-sync storage operations (ENC-522). Implementations
 * own DAO access and at-rest encryption; callers pass plain values.
 */
interface MessageFileCloudSyncPort {
    suspend fun pendingUploads(): List<PendingMessageFileUpload>

    suspend fun pendingDeletionIds(): List<String>

    suspend fun markFailed(id: String)

    suspend fun markUploaded(
        id: String,
        plainRemoteUrl: String,
    )

    suspend fun markCloudDeleted(id: String)
}
