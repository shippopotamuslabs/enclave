package com.browntowndev.enclave.core.infrastructure.data.download
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.DownloadRequestKind
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.DownloadWorkRequest
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException

internal const val MODEL_DOWNLOAD_ORCHESTRATOR_TAG = "ModelDownloadOrchestrator"

internal class ModelDownloadOrchestratorImplDelegate(
    private val logger: LoggingPort,
    private val workScheduler: DownloadWorkScheduler,
    private val stateManager: DownloadStateManager,
    private val emitter: DownloadExpectedFailureEmitter,
) {
    suspend fun dispatchDownloadOrLocalInstall(
        assetsToEnqueue: List<LocalModelAsset>,
        localZipShas: Set<String>,
        sessionId: String,
        wifiOnly: Boolean,
    ): Boolean {
        val uniqueAssets = assetsToEnqueue.distinctBy { it.metadata.sha256 }
        val (localZipAssets, remoteAssets) = uniqueAssets.partition { it.metadata.sha256 in localZipShas }
        val fileSpecs = remoteAssets.map(::toDownloadFileSpec)
        val request =
            DownloadWorkRequest(
                files = fileSpecs,
                sessionId = sessionId,
                requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                targetModelId = null,
                wifiOnly = wifiOnly,
                localInstallShas = localZipAssets.map { it.metadata.sha256 },
            )

        if (localZipAssets.isNotEmpty()) {
            logger.info(
                MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                "Routing ${localZipAssets.size} verified local zip pack(s) to offline extraction " +
                    "and ${fileSpecs.size} asset(s) to remote download.",
            )
        } else {
            logger.info(
                MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                "Enqueuing ${assetsToEnqueue.size} assets for ${fileSpecs.size} physical downloads: ${
                    assetsToEnqueue.joinToString { asset ->
                        val label =
                            asset.metadata.displayName.ifBlank {
                                asset.configurations.firstOrNull()?.displayName ?: asset.metadata.localFileName
                            }
                        asset.metadata.utilityType?.let { "${it.name} -> $label" } ?: label
                    }
                }",
            )
        }

        if (!enqueueOrReportFailure(request)) {
            return false
        }

        // Set DOWNLOADING status immediately for remote work — WorkManager handles WiFi gating
        // via UNMETERED constraint. Pure local extraction jumps straight to FINALIZING.
        stateManager.updateStatus(
            if (request.isLocalOnly) DownloadStatus.FINALIZING else DownloadStatus.DOWNLOADING,
        )
        return true
    }

    /**
     * Enqueues [request], or reports the failure and returns false:
     * sets ERROR state and emits the single orchestrator-layer EXPECTED
     * outcome (ENC-1187). Both branches fire before any worker runs, so
     * no worker outcome can fire for the same failure.
     */
    private suspend fun enqueueOrReportFailure(request: DownloadWorkRequest): Boolean =
        try {
            workScheduler.enqueue(request)
            true
        } catch (e: DownloadWorkPayloadTooLargeException) {
            val errorMsg =
                "Too many models to download in one batch (${e.fileSpecCount} files). " +
                    "Try again after removing unused models."
            logger.error(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, errorMsg, e)
            stateManager.updateState { copy(status = DownloadStatus.ERROR, errorMessage = errorMsg) }
            // The exception is an IllegalArgumentException, so the
            // concrete fallback is VALIDATION_FAILED.
            emitter.emitExpectedFailure(
                tag = MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                operationName = ModelDownloadOrchestratorImpl.OPERATION_NAME,
                errorType =
                    DownloadHttpErrors.operationErrorType(e)
                        .takeIf { it != OperationErrorType.UNKNOWN }
                        ?: OperationErrorType.VALIDATION_FAILED,
                boundedMessage = "payload_too_large;files=${e.fileSpecCount}",
            )
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errorMsg = "Failed to start download. Please try again."
            logger.error(MODEL_DOWNLOAD_ORCHESTRATOR_TAG, errorMsg, e)
            stateManager.updateState { copy(status = DownloadStatus.ERROR, errorMessage = errorMsg) }
            // Typed causes keep their mapped type; unclassified causes
            // fall back to HTTP_5XX, never UNKNOWN.
            emitter.emitExpectedFailure(
                tag = MODEL_DOWNLOAD_ORCHESTRATOR_TAG,
                operationName = ModelDownloadOrchestratorImpl.OPERATION_NAME,
                errorType =
                    DownloadHttpErrors.operationErrorType(e)
                        .takeIf { it != OperationErrorType.UNKNOWN }
                        ?: OperationErrorType.HTTP_5XX,
                boundedMessage = "enqueue_failed",
            )
            false
        }

    fun toDownloadFileSpec(asset: LocalModelAsset): DownloadFileSpec =
        DownloadFileSpec(
            remoteFileName = asset.metadata.remoteFileName,
            localFileName = asset.metadata.localFileName,
            sha256 = asset.metadata.sha256,
            sizeInBytes = asset.metadata.sizeInBytes,
            huggingFaceModelName = asset.metadata.huggingFaceModelName,
            huggingFacePath = asset.metadata.huggingFacePath,
            huggingFaceRevision = asset.metadata.huggingFaceRevision,
            source = asset.metadata.source.name,
            modelFileFormat = asset.metadata.modelFileFormat.name,
            utilityType = asset.metadata.utilityType?.name,
            mmprojRemoteFileName = asset.metadata.mmprojRemoteFileName,
            mmprojLocalFileName = asset.metadata.mmprojLocalFileName,
            mmprojSha256 = asset.metadata.mmprojSha256,
            mmprojSizeInBytes = asset.metadata.mmprojSizeInBytes,
        )
}

internal fun LocalModelAsset.matchesPhysicalAsset(other: LocalModelAsset): Boolean =
    metadata.sha256 == other.metadata.sha256 &&
        metadata.localFileName == other.metadata.localFileName &&
        metadata.modelFileFormat == other.metadata.modelFileFormat
