package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.repository.LibraryCloudBlobPaths
import com.browntowndev.enclave.application.port.repository.LibraryCloudSyncPort
import com.browntowndev.enclave.application.port.repository.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.decryptBytesLegacyFallback
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Materializes cloud `LibraryItem` binaries and previews whose bytes never landed
 * locally (ENC-1087): downloads ciphertext from `users/{uid}/`, decrypts with the
 * cached DEK (preserving legacy null-AAD fallback for studio media), and delegates
 * local encrypted persistence to [LibraryCloudSyncPort].
 */
class DownloadLibraryBlobsFromCloudUseCase
    @Inject
    constructor(
        private val syncPort: LibraryCloudSyncPort,
        private val cloudStoragePort: CloudStoragePort,
        private val cryptoManager: CryptoManagerPort,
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
            if (!cryptoManager.hasCachedKey()) {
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

        private fun isSessionValid(expectedUid: String): Boolean = userIdProvider() == expectedUid && cryptoManager.hasCachedKey()

        private suspend fun downloadPrimary(
            expectedUid: String,
            item: PendingLibraryBlobDownload,
            failures: MutableList<Throwable>,
        ) {
            downloadAndDecrypt(
                path = LibraryCloudBlobPaths.primaryBlobPath(expectedUid, item.id, item.sourceKind),
                aad = LibraryCloudBlobPaths.primaryBlobAad(item.id, item.sourceKind),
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
            downloadAndDecrypt(
                path = LibraryCloudBlobPaths.previewBlobPath(expectedUid, item.id),
                aad = LibraryCloudBlobPaths.previewBlobAad(item.id),
                failures = failures,
            ) { decrypted ->
                syncPort.materializeDownloadedPreview(item.id, decrypted)
            }
        }

        private suspend fun downloadAndDecrypt(
            path: String,
            aad: ByteArray,
            failures: MutableList<Throwable>,
            onDecrypted: suspend (ByteArray) -> Unit,
        ) {
            try {
                val encryptedBytes = cloudStoragePort.downloadBytes(path, MAX_DOWNLOAD_BYTES)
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

        private companion object {
            const val MAX_DOWNLOAD_BYTES = 256L * 1024 * 1024
        }
    }
