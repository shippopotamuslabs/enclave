package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.content.BlobIntegrityException
import com.browntowndev.enclave.application.port.content.LegacyBlobNotConvertedException
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.port.content.decodeBlobManifest
import com.browntowndev.enclave.application.port.content.downloadVerifiedBlob
import com.browntowndev.enclave.application.port.content.isBlobManifest
import com.browntowndev.enclave.application.port.content.libraryBlobEntityId
import com.browntowndev.enclave.application.port.content.libraryPreviewEntityId
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobDownloadSyncPort
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDownload
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Materializes cloud `LibraryItem` binaries and previews whose bytes never landed
 * locally. ENC-1388: entities whose remote-url slot holds a blob manifest
 * decrypt through the chunked user-content endpoints and verify the
 * full-blob SHA3-256 before any local cache write. ENC-1389 deleted the
 * legacy device-key Storage read: a non-manifest (legacy Storage URL or
 * absent) remote state now fails closed with the retryable
 * [LegacyBlobNotConvertedException] classification and materializes no
 * bytes; the startup legacy rewrite pass converts such entities to
 * manifests first, so a legacy entity seen before the rewrite completes
 * fails closed and stays retriable (the worker retries), never
 * wrong-bytes. A malformed or tampered manifest stays the terminal
 * [BlobIntegrityException].
 */
class DownloadLibraryBlobsFromCloudUseCase
    @Inject
    constructor(
        private val syncPort: LibraryBlobDownloadSyncPort,
        private val cryptoManager: CryptoManagerPort,
        private val userContentPort: UserContentPort,
        private val userIdProvider: () -> String?,
    ) {
        sealed interface Outcome {
            data object Locked : Outcome

            data object NoWork : Outcome

            data object Aborted : Outcome

            data class Completed(
                val failures: List<Throwable>,
            ) : Outcome
        }

        suspend operator fun invoke(expectedUid: String): Outcome {
            if (!cryptoManager.isDeviceKeyAvailable()) {
                return Outcome.Locked
            }
            val pending = syncPort.pendingDownloads()
            if (pending.isEmpty()) return Outcome.NoWork

            val failures = mutableListOf<Throwable>()
            for (item in pending) {
                if (!isSessionValid(expectedUid)) {
                    return Outcome.Aborted
                }
                if (item.needsPrimaryBlob) {
                    downloadPrimary(item, failures)
                }
                if (item.needsPreviewBlob) {
                    if (!isSessionValid(expectedUid)) return Outcome.Aborted
                    downloadPreview(item, failures)
                }
            }
            return Outcome.Completed(failures)
        }

        private fun isSessionValid(expectedUid: String): Boolean = userIdProvider() == expectedUid && cryptoManager.isDeviceKeyAvailable()

        private suspend fun downloadPrimary(
            item: PendingLibraryBlobDownload,
            failures: MutableList<Throwable>,
        ) {
            val remote = item.remoteUrl
            if (!isBlobManifest(remote)) {
                failures +=
                    LegacyBlobNotConvertedException(
                        "Library item ${item.id} remote state is not a blob manifest; " +
                            "failing closed until the legacy rewrite converts it",
                    )
                return
            }
            downloadChunked(remote, libraryBlobEntityId(item.id), failures) { decrypted ->
                syncPort.materializeDownloadedFile(item.id, decrypted)
            }
        }

        private suspend fun downloadPreview(
            item: PendingLibraryBlobDownload,
            failures: MutableList<Throwable>,
        ) {
            val remote = item.remotePreviewUrl
            if (!isBlobManifest(remote)) {
                failures +=
                    LegacyBlobNotConvertedException(
                        "Library preview ${item.id} remote state is not a blob manifest; " +
                            "failing closed until the legacy rewrite converts it",
                    )
                return
            }
            downloadChunked(remote, libraryPreviewEntityId(item.id), failures) { decrypted ->
                syncPort.materializeDownloadedPreview(item.id, decrypted)
            }
        }

        private suspend fun downloadChunked(
            remoteManifest: String?,
            expectedEntityId: String,
            failures: MutableList<Throwable>,
            onVerified: suspend (ByteArray) -> Unit,
        ) {
            val manifest =
                decodeBlobManifest(remoteManifest)
            if (manifest == null) {
                failures += BlobIntegrityException("Malformed blob manifest; failing closed")
                return
            }
            // ENC-1388 entity binding: a manifest sealed for another item
            // (or for the preview instead of the primary) must never
            // materialize here, even if its hashes verify.
            if (manifest.entityId != expectedEntityId) {
                failures +=
                    BlobIntegrityException(
                        "Blob manifest entity ${manifest.entityId} does not match expected $expectedEntityId; failing closed",
                    )
                return
            }
            try {
                // Verification completes inside downloadVerifiedBlob; the
                // local cache write happens only with verified bytes.
                val verified = userContentPort.downloadVerifiedBlob(manifest)
                onVerified(verified)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += e
            }
        }
    }
