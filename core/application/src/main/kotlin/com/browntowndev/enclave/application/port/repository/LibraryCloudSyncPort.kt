package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.security.VaultAadContexts

/**
 * Canonical Firebase Storage object paths and AES-GCM AAD contexts for
 * encrypted `LibraryItem` blobs under `users/{uid}/` (ENC-1087).
 *
 * `STUDIO_MEDIA` keeps its legacy `users/{uid}/media/{id}` path and
 * `"StudioMediaEntity"` AAD owner so existing cloud blobs stay readable.
 */
object LibraryCloudBlobPaths {
    fun primaryBlobPath(
        userId: String,
        itemId: String,
        sourceKind: LibrarySourceKind,
    ): String =
        when (sourceKind) {
            LibrarySourceKind.STUDIO_MEDIA -> "users/$userId/media/$itemId"
            LibrarySourceKind.DOCGEN,
            LibrarySourceKind.CAC,
            -> "users/$userId/library/$itemId"
        }

    fun previewBlobPath(
        userId: String,
        itemId: String,
    ): String = "users/$userId/library/$itemId/preview"

    fun primaryBlobAad(
        itemId: String,
        sourceKind: LibrarySourceKind,
    ): ByteArray =
        when (sourceKind) {
            LibrarySourceKind.STUDIO_MEDIA -> VaultAadContexts.cloudBlob("StudioMediaEntity", itemId)
            LibrarySourceKind.DOCGEN,
            LibrarySourceKind.CAC,
            -> VaultAadContexts.cloudBlob("LibraryItemEntity", itemId)
        }

    fun previewBlobAad(itemId: String): ByteArray = VaultAadContexts.cloudBlob("LibraryItemPreview", itemId)
}

/** One pending `LibraryItem` blob upload row, with URIs/URLs already decrypted by the adapter. */
data class PendingLibraryBlobUpload(
    val id: String,
    val sourceKind: LibrarySourceKind,
    val localUri: String,
    val previewUri: String?,
    val remoteUrl: String?,
    val remotePreviewUrl: String?,
    val stagingDownloadUrl: String?,
)

/** One soft-deleted `LibraryItem` whose cloud blob(s) must be purged. */
data class PendingLibraryBlobDeletion(
    val id: String,
    val sourceKind: LibrarySourceKind,
    val hasRemotePreview: Boolean,
)

/** One cloud-uploaded `LibraryItem` missing its local file and/or local preview. */
data class PendingLibraryBlobDownload(
    val id: String,
    val sourceKind: LibrarySourceKind,
    val mimeType: String,
    val mediaType: String?,
    val needsPrimaryBlob: Boolean,
    val needsPreviewBlob: Boolean,
)

/**
 * Unified `LibraryItem` cloud-sync storage operations (ENC-1087).
 * Implementations own DAO access, at-rest URI/URL encryption, and local file I/O;
 * callers pass plain URLs and decrypted byte arrays.
 */
// ENC-943 (TooManyFunctions, 11 functions): Single cohesive port for the LibraryItem cloud-blob lifecycle (upload, preview, delete, download).
@Suppress("TooManyFunctions")
interface LibraryCloudSyncPort {
    suspend fun pendingUploads(): List<PendingLibraryBlobUpload>

    suspend fun pendingDeletions(): List<PendingLibraryBlobDeletion>

    suspend fun pendingDownloads(): List<PendingLibraryBlobDownload>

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

    suspend fun materializeDownloadedFile(
        id: String,
        bytes: ByteArray,
    )

    suspend fun materializeDownloadedPreview(
        id: String,
        bytes: ByteArray,
    )
}
