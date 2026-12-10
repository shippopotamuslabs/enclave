package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.decryptBytesLegacyFallback
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Materializes cloud studio media whose bytes never landed locally
 * (ENC-522): downloads encrypted blobs, decrypts with the cached DEK,
 * and repoints rows at local files via [StudioPort]. The driving
 * worker owns origin-UID verification and WorkManager mapping.
 */
class DownloadStudioMediaFromCloudUseCase
    @Inject
    constructor(
        private val studioRepository: StudioPort,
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
            val pending = studioRepository.getMediaPendingDownload()
            if (pending.isEmpty()) return Outcome.NoWork

            val failures = mutableListOf<Throwable>()
            for (media in pending) {
                if (userIdProvider() != expectedUid || !cryptoManager.hasCachedKey()) {
                    return Outcome.Aborted
                }
                try {
                    val encryptedBytes =
                        cloudStoragePort.downloadBytes("users/$expectedUid/media/${media.id}", MAX_DOWNLOAD_BYTES)
                    // ENC-356 slice D: row-bound context first, legacy null-AAD second.
                    val decrypted =
                        cryptoManager.decryptBytesLegacyFallback(
                            encryptedBytes,
                            VaultAadContexts.cloudBlob("StudioMediaEntity", media.id),
                        )
                    val failure = decrypted.exceptionOrNull()
                    if (failure != null) {
                        failures += failure
                        continue
                    }
                    studioRepository.materializeDownloadedMedia(media.id, decrypted.getOrThrow())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures += e
                }
            }
            return Outcome.Completed(failures)
        }

        private companion object {
            const val MAX_DOWNLOAD_BYTES = 256L * 1024 * 1024
        }
    }
