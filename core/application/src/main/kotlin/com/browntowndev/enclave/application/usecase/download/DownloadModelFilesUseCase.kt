package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.application.port.download.ModelUrlProviderPort
import com.browntowndev.enclave.domain.model.download.DownloadArtifact
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.download.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.totalArtifactSizeInBytes
import com.browntowndev.enclave.domain.model.error.FileDownloadException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/** Shared batch state and callbacks for one download pass (ENC-1432 grouping). */
private class DownloadBatch(
    val semaphore: Semaphore,
    val artifactLocks: ConcurrentHashMap<String, Mutex>,
    val failures: ConcurrentHashMap<String, String>,
    val onProgressUpdate: (spec: DownloadFileSpec, status: FileStatus, bytesDownloaded: Long, totalBytes: Long) -> Unit,
    val onForceProgressUpdate: suspend () -> Unit,
)

/**
 * Downloads all artifacts for the given specs with bounded concurrency
 * (ENC-521). Progress/completion is reported through [onProgressUpdate]
 * callbacks so driving workers own tracker/notification mechanics;
 * resume-offset bookkeeping lives in the downloader adapter behind
 * [FileDownloaderPort.prepareResumeOffset].
 */
class DownloadModelFilesUseCase
    @Inject
    constructor(
        private val fileDownloader: FileDownloaderPort,
        private val modelUrlProvider: ModelUrlProviderPort,
    ) {
        companion object {
            /** Prefix of the per-file timeout failure text this use case produces. */
            const val TIMED_OUT_MESSAGE_PREFIX = "Download timed out"

            /** Prefix of the per-file connection-reset failure text this use case produces. */
            const val CONNECTION_RESET_MESSAGE_PREFIX = "Connection reset"

            /** Delay before the next attempt after a retryable per-file failure. */
            const val RETRY_DELAY_MS = 500L
        }

        data class Outcome(
            val downloadedShas: List<String>,
            val failuresBySha: Map<String, String>,
        )

        suspend operator fun invoke(
            specs: List<DownloadFileSpec>,
            targetDir: ModelDownloadDir,
            preservedFailures: Map<String, String>,
            onProgressUpdate: (
                spec: DownloadFileSpec,
                status: FileStatus,
                bytesDownloaded: Long,
                totalBytes: Long,
            ) -> Unit = { _, _, _, _ -> },
            onForceProgressUpdate: suspend () -> Unit = {},
        ): Outcome {
            val uniqueSpecs = specs.distinctBy { it.sha256 }
            val semaphore = Semaphore(ModelConfig.CONCURRENT_DOWNLOADS)
            val artifactLocks = ConcurrentHashMap<String, Mutex>()
            val failures = ConcurrentHashMap<String, String>()

            val downloadedShas =
                coroutineScope {
                    uniqueSpecs
                        .map { spec ->
                            async {
                                downloadOne(
                                    spec = spec,
                                    targetDir = targetDir,
                                    preservedFailures = preservedFailures,
                                    batch =
                                        DownloadBatch(
                                            semaphore = semaphore,
                                            artifactLocks = artifactLocks,
                                            failures = failures,
                                            onProgressUpdate = onProgressUpdate,
                                            onForceProgressUpdate = onForceProgressUpdate,
                                        ),
                                )
                            }
                        }.awaitAll()
                        .filterNotNull()
                }
            return Outcome(downloadedShas = downloadedShas, failuresBySha = failures)
        }

        /**
         * Downloads one spec under the shared semaphore and returns its sha on success
         * (including preserved failures, which skip the download), or null after recording
         * the failure. Retryable transport failures pause before the next attempt.
         */
        private suspend fun downloadOne(
            spec: DownloadFileSpec,
            targetDir: ModelDownloadDir,
            preservedFailures: Map<String, String>,
            batch: DownloadBatch,
        ): String? {
            if (spec.sha256 in preservedFailures) {
                return spec.sha256
            }
            return try {
                batch.semaphore.withPermit {
                    downloadSpec(
                        spec = spec,
                        targetDir = targetDir,
                        artifactLocks = batch.artifactLocks,
                        onProgressUpdate = batch.onProgressUpdate,
                        onForceProgressUpdate = batch.onForceProgressUpdate,
                    )
                }
                spec.sha256
            } catch (e: CancellationException) {
                throw e
            } catch (e: FileDownloadException) {
                batch.failures[spec.sha256] = errorMessageFor(e)
                delay(RETRY_DELAY_MS)
                null
            } catch (e: SocketTimeoutException) {
                batch.failures[spec.sha256] = "$TIMED_OUT_MESSAGE_PREFIX: ${e.message}"
                delay(RETRY_DELAY_MS)
                null
            } catch (e: SocketException) {
                batch.failures[spec.sha256] = "$CONNECTION_RESET_MESSAGE_PREFIX: ${e.message}"
                delay(RETRY_DELAY_MS)
                null
            } catch (e: Exception) {
                batch.failures[spec.sha256] = e.message ?: "Download failed"
                null
            }
        }

        private fun errorMessageFor(e: FileDownloadException): String =
            when (val cause = e.cause) {
                is SocketTimeoutException -> "$TIMED_OUT_MESSAGE_PREFIX: ${cause.message}"
                is SocketException -> "$CONNECTION_RESET_MESSAGE_PREFIX: ${cause.message}"
                else -> e.message ?: "Download failed"
            }

        private suspend fun downloadSpec(
            spec: DownloadFileSpec,
            targetDir: ModelDownloadDir,
            artifactLocks: ConcurrentHashMap<String, Mutex>,
            onProgressUpdate: (DownloadFileSpec, FileStatus, Long, Long) -> Unit,
            onForceProgressUpdate: suspend () -> Unit,
        ) {
            val artifacts = spec.requiredArtifacts()
            val totalExpectedBytes = spec.totalArtifactSizeInBytes()

            val allArtifactsPresent =
                artifacts.all { artifact ->
                    fileDownloader.isDownloadCompleteOnDisk(targetDir, ModelFileName(artifact.localFileName), artifact.sizeInBytes)
                }
            if (allArtifactsPresent) {
                onProgressUpdate(spec, FileStatus.COMPLETE, totalExpectedBytes, totalExpectedBytes)
                onForceProgressUpdate()
                return
            }

            onProgressUpdate(spec, FileStatus.DOWNLOADING, 0L, totalExpectedBytes)

            var completedBytes = 0L
            artifacts.forEach { artifact ->
                val artifactLock = artifactLocks.getOrPut(artifact.localFileName) { Mutex() }
                artifactLock.withLock {
                    val downloadUrl = modelUrlProvider.getModelDownloadUrl(specWithArtifactName(spec, artifact))
                    if (fileDownloader.isDownloadCompleteOnDisk(targetDir, ModelFileName(artifact.localFileName), artifact.sizeInBytes)) {
                        completedBytes += artifact.sizeInBytes
                        return@withLock
                    }
                    val existingBytes = fileDownloader.prepareResumeOffset(targetDir, ModelFileName(artifact.localFileName))
                    val downloadResult =
                        fileDownloader.downloadFile(
                            config =
                                FileDownloaderPort.FileDownloadConfig(
                                    filename = ModelFileName(artifact.localFileName),
                                    expectedSha256 = artifact.sha256,
                                    expectedSizeBytes = artifact.sizeInBytes,
                                ),
                            downloadUrl = downloadUrl,
                            targetDir = targetDir,
                            existingBytes = existingBytes,
                            progressCallback =
                                object : FileDownloaderPort.ProgressCallback {
                                    override fun onProgress(
                                        bytesDownloaded: Long,
                                        totalBytes: Long,
                                    ) {
                                        onProgressUpdate(
                                            spec,
                                            FileStatus.DOWNLOADING,
                                            completedBytes + bytesDownloaded,
                                            totalExpectedBytes.coerceAtLeast(completedBytes + totalBytes),
                                        )
                                    }
                                },
                        )
                    completedBytes += downloadResult.totalBytes
                }
            }

            onProgressUpdate(spec, FileStatus.COMPLETE, totalExpectedBytes, totalExpectedBytes)
            onForceProgressUpdate()
        }

        private fun specWithArtifactName(
            spec: DownloadFileSpec,
            artifact: DownloadArtifact,
        ): DownloadFileSpec =
            spec.copy(
                remoteFileName = artifact.remoteFileName,
                localFileName = artifact.localFileName,
            )
    }
