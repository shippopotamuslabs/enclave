package com.browntowndev.enclave.application.port.sync

import com.browntowndev.enclave.domain.model.library.LibrarySourceKind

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
    val needsPrimaryBlob: Boolean,
    val needsPreviewBlob: Boolean,
)

/**
 * Opaque cloud storage address for one encrypted blob.
 * Infrastructure builds [path] and [aad]; callers pass them to storage and crypto ports as-is.
 */
class LibraryBlobLocation(
    val path: String,
    val aad: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is LibraryBlobLocation && path == other.path && aad.contentEquals(other.aad)

    override fun hashCode(): Int = 31 * path.hashCode() + aad.contentHashCode()
}
