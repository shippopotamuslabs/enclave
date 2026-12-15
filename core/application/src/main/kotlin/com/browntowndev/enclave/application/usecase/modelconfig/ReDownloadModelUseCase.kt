package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.DownloadRequestKind
import com.browntowndev.enclave.domain.model.download.DownloadWorkRequest
import com.browntowndev.enclave.domain.model.download.ScheduledDownload
import com.browntowndev.enclave.application.port.download.DownloadWorkSchedulerPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import java.util.UUID
import javax.inject.Inject

/**
 * Use case to re-download a soft-deleted local model.
 *
 * This use case schedules the download pipeline and returns session metadata.
 * Repository restoration is handled by DownloadFinalizeWorker AFTER bytes land,
 * ensuring the database is never in an inconsistent state where the model is
 * "restored" but the physical file is still missing.
 */
open class ReDownloadModelUseCase
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
        private val downloadWorkScheduler: DownloadWorkSchedulerPort,
    ) {
        /**
         * Schedules re-download for a soft-deleted model.
         *
         * IMPORTANT: This does NOT call restoreSoftDeletedModel() here.
         * The restoration happens in DownloadFinalizeWorker after bytes are verified.
         *
         * @param modelId The ID of the soft-deleted model to re-download
         * @return Result containing ScheduledDownload with session metadata for UI tracking
         */
        open suspend operator fun invoke(modelId: LocalModelId): Result<ScheduledDownload> {
            // 1. Get the existing model asset (which is currently soft-deleted)
            val existingAsset =
                suspendRunCatching { localModelRepository.getAssetById(modelId) }
                    .getOrElse { return Result.failure(it) }
                    ?: return Result.failure(
                        IllegalStateException("Soft-deleted model $modelId not found in repository"),
                    )

            return suspendRunCatching {
                // 2. Build DownloadFileSpec from the soft-deleted asset
                val fileSpec =
                    DownloadFileSpec(
                        remoteFileName = existingAsset.metadata.remoteFileName,
                        localFileName = existingAsset.metadata.localFileName,
                        sha256 = existingAsset.metadata.sha256,
                        sizeInBytes = existingAsset.metadata.sizeInBytes,
                        huggingFaceModelName = existingAsset.metadata.huggingFaceModelName,
                        huggingFacePath = existingAsset.metadata.huggingFacePath,
                        huggingFaceRevision = existingAsset.metadata.huggingFaceRevision,
                        source = existingAsset.metadata.source.name,
                        modelFileFormat = existingAsset.metadata.modelFileFormat.name,
                        mmprojRemoteFileName = existingAsset.metadata.mmprojRemoteFileName,
                        mmprojLocalFileName = existingAsset.metadata.mmprojLocalFileName,
                        mmprojSha256 = existingAsset.metadata.mmprojSha256,
                        mmprojSizeInBytes = existingAsset.metadata.mmprojSizeInBytes,
                    )

                // 3. Create a new session ID for progress tracking
                val sessionId = UUID.randomUUID().toString()

                // 4. Build and enqueue the structured request
                val request =
                    DownloadWorkRequest(
                        files = listOf(fileSpec),
                        sessionId = sessionId,
                        requestKind = DownloadRequestKind.RESTORE_SOFT_DELETED_MODEL,
                        targetModelId = modelId,
                        wifiOnly = true,
                    )

                downloadWorkScheduler.enqueue(request)

                // 5. Return session metadata for UI progress tracking
                ScheduledDownload(
                    sessionId = sessionId,
                    requestKind = DownloadRequestKind.RESTORE_SOFT_DELETED_MODEL,
                    targetModelId = modelId,
                )
            }
        }
    }
