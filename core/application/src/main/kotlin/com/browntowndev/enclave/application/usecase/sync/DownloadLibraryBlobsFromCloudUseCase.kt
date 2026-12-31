package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobDownloadSyncPort
import com.browntowndev.enclave.application.port.sync.PendingLibraryBlobDownload
import com.browntowndev.enclave.application.port.security.decryptBytesLegacyFallback
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Materializes cloud `LibraryItem` binaries and previews whose bytes never landed
 * locally: downloads ciphertext from `users/{uid}/`, decrypts with the
 * cached DEK (preserving legacy null-AAD fallback for studio media), and delegates
 * local encrypted persistence to [LibraryBlobDownloadSyncPort].
 */
class DownloadLibraryBlobsFromCloudUseCase
    @Inject
    constructor(
        private val syncPort: LibraryBlobDownloadSyncPort,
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
            val location = syncPort.previewBlobLocation(expectedUid, item.id)
            downloadAndDecrypt(
                path = location.path,
                aad = location.aad,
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
