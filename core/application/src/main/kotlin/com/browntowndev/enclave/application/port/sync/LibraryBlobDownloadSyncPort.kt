package com.browntowndev.enclave.application.port.sync

import com.browntowndev.enclave.domain.model.library.LibrarySourceKind

/**
 * Download-side `LibraryItem` cloud-blob operations.
 * Implementations own DAO access, at-rest URI/URL encryption, local file I/O,
 * and cloud path/AAD construction; callers pass decrypted byte arrays.
 */
interface LibraryBlobDownloadSyncPort {
    suspend fun pendingDownloads(): List<PendingLibraryBlobDownload>

    /**
     * UPLOADED rows whose decrypted remote slot still holds non-manifest
     * (legacy) state, regardless of local file presence (ENC-1389). The
     * startup rewrite enumerates candidates here, not via
     * [pendingDownloads], so an entity whose local file already landed
     * still converts its cloud blob to a manifest.
     */
    suspend fun legacyBlobCandidateRows(): List<PendingLibraryBlobDownload>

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
