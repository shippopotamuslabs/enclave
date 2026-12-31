package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.content.BlobIntegrityException
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.port.content.decodeBlobManifest
import com.browntowndev.enclave.application.port.content.downloadVerifiedBlob
import com.browntowndev.enclave.application.port.content.isBlobManifest
import com.browntowndev.enclave.application.port.content.libraryBlobEntityId
import com.browntowndev.enclave.application.port.content.libraryPreviewEntityId
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobDownloadSyncPort
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.port.security.decryptBytesLegacyFallback
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Materializes cloud `LibraryItem` binaries and previews whose bytes never landed
 * locally. ENC-1388: entities whose remote-url slot holds a blob manifest
 * decrypt through the chunked user-content endpoints and verify the
 * full-blob SHA3-256 before any local cache write; entities with a legacy
 * Firebase Storage URL keep the device-key Storage read (ENC-1389 removal
 * target). An entity with neither manifest nor legacy state fails closed.
 */
class DownloadLibraryBlobsFromCloudUseCase
    @Inject
    constructor(
        private val syncPort: LibraryBlobDownloadSyncPort,
        private val cloudStoragePort: CloudStoragePort,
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
                    downloadPrimary(expectedUid, item, failures)
                }
                if (item.needsPreviewBlob) {
                    if (!isSessionValid(expectedUid)) return Outcome.Aborted
                    downloadPreview(expectedUid, item, failures)
                }
            }
            return Outcome.Completed(failures)
        }

        private fun isSessionValid(expectedUid: String): Boolean = userIdProvider() == expectedUid && cryptoManager.isDeviceKeyAvailable()

        private suspend fun downloadPrimary(
            expectedUid: String,
            item: PendingLibraryBlobDownload,
            failures: MutableList<Throwable>,
        ) {
            val remote = item.remoteUrl
            if (isBlobManifest(remote)) {
                downloadChunked(remote, libraryBlobEntityId(item.id), failures) { decrypted ->
                    syncPort.materializeDownloadedFile(item.id, decrypted)
                }
                return
            }
            if (remote.isNullOrBlank()) {
                failures += IllegalStateException("No blob manifest or legacy remote state for library item ${item.id}")
                return
            }
            // Legacy read path (ENC-1389 removal target): device-key
            // Firebase Storage ciphertext under the canonical path.
            val location = syncPort.primaryBlobLocation(expectedUid, item.id, item.sourceKind)
            downloadAndDecrypt(
                path = location.path,
                aad = location.aad,
                failures = failures,
            ) { decrypted ->
                syncPort.materializeDownloadedFile(item.id, decrypted)
            }
        }

        private suspend fun downloadPreview(
            expectedUid: String,
            item: PendingLibraryBlobDownload,
            failures: MutableList<Throwable>,
        ) {
            val remote = item.remotePreviewUrl
            if (isBlobManifest(remote)) {
                downloadChunked(remote, libraryPreviewEntityId(item.id), failures) { decrypted ->
                    syncPort.materializeDownloadedPreview(item.id, decrypted)
                }
                return
            }
            if (remote.isNullOrBlank()) {
                failures += IllegalStateException("No blob manifest or legacy remote state for library preview ${item.id}")
                return
            }
            // Legacy read path (ENC-1389 removal target).
            val location = syncPort.previewBlobLocation(expectedUid, item.id)
            downloadAndDecrypt(
                path = location.path,
                aad = location.aad,
                failures = failures,
            ) { decrypted ->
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

        private suspend fun downloadAndDecrypt(
            path: String,
            aad: ByteArray,
            failures: MutableList<Throwable>,
            onDecrypted: suspend (ByteArray) -> Unit,
        ) {
            try {
                val encryptedBytes = cloudStoragePort.downloadBytes(path)
                val decrypted = cryptoManager.decryptBytesLegacyFallback(encryptedBytes, aad)
                val failure = decrypted.exceptionOrNull()
                if (failure != null) {
                    failures += failure
                    return
                }
                onDecrypted(decrypted.getOrThrow())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += e
            }
        }
    }
