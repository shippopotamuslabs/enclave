package com.browntowndev.enclave.application.port.sync

import com.browntowndev.enclave.domain.model.library.LibrarySourceKind

/**
 * Download-side `LibraryItem` cloud-blob operations.
 * Implementations own DAO access, at-rest URI/URL encryption, local file I/O,
 * and cloud path/AAD construction; callers pass decrypted byte arrays.
 */
interface LibraryBlobDownloadSyncPort {
    suspend fun pendingDownloads(): List<PendingLibraryBlobDownload>

    suspend fun materializeDownloadedFile(
        id: String,
        bytes: ByteArray,
    )

    suspend fun materializeDownloadedPreview(
        id: String,
        bytes: ByteArray,
    )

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
