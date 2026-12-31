package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.sync.LibraryBlobDownloadSyncPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobLocation
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDownload
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.security.VaultAadContexts

/** Handwritten in-memory fake for [LibraryBlobDownloadSyncPort] with seed, failure, and reset controls. */
class FakeLibraryBlobDownloadSyncPort : LibraryBlobDownloadSyncPort {
    var pendingDownloadsList: List<PendingLibraryBlobDownload> = emptyList()

    /** When set, [legacyBlobCandidateRows] returns this instead of deriving from [pendingDownloadsList]. */
    var legacyBlobCandidateRowsList: List<PendingLibraryBlobDownload>? = null

    var legacyBlobCandidateRowsCallCount: Int = 0
        private set
    val materializedFiles: MutableMap<String, ByteArray> = mutableMapOf()
    val materializedPreviews: MutableMap<String, ByteArray> = mutableMapOf()
    var pendingDownloadsCallCount: Int = 0
        private set

    var materializeDownloadedFileFailure: Throwable? = null
    var materializeDownloadedPreviewFailure: Throwable? = null

    override suspend fun pendingDownloads(): List<PendingLibraryBlobDownload> {
        pendingDownloadsCallCount++
        return pendingDownloadsList
    }

    override suspend fun legacyBlobCandidateRows(): List<PendingLibraryBlobDownload> {
        legacyBlobCandidateRowsCallCount++
        return legacyBlobCandidateRowsList ?: pendingDownloadsList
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

    override fun primaryBlobLocation(
        userId: String,
        itemId: String,
        sourceKind: LibrarySourceKind,
    ): LibraryBlobLocation {
        val path =
            when (sourceKind) {
                LibrarySourceKind.STUDIO_MEDIA -> "users/$userId/media/$itemId"
                LibrarySourceKind.DOCGEN, LibrarySourceKind.CAC -> "users/$userId/library/$itemId"
            }
        val aadOwner =
            when (sourceKind) {
                LibrarySourceKind.STUDIO_MEDIA -> "StudioMediaEntity"
                LibrarySourceKind.DOCGEN, LibrarySourceKind.CAC -> "LibraryItemEntity"
            }
        return LibraryBlobLocation(path, VaultAadContexts.cloudBlob(aadOwner, itemId))
    }

    override fun previewBlobLocation(
        userId: String,
        itemId: String,
    ): LibraryBlobLocation =
        LibraryBlobLocation(
            "users/$userId/library/$itemId/preview",
            VaultAadContexts.cloudBlob("LibraryItemPreview", itemId),
        )
}
