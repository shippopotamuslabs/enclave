package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.DownloadRequestKind
import com.browntowndev.enclave.domain.model.download.DownloadWorkRequest
import com.browntowndev.enclave.domain.model.download.ScheduledDownload
import com.browntowndev.enclave.application.port.download.DownloadWorkSchedulerPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.resolveOptionalPackId
import com.browntowndev.enclave.domain.util.suspendRunCatching
import java.util.UUID
import javax.inject.Inject

/**
 * Use case to download a local model whose files are not on disk: either a
 * soft-deleted model (no configurations left) or a registered standalone model
 * that was never downloaded (configurations present, files absent — ENC-911).
 *
 * This use case schedules the download pipeline and returns session metadata.
 * Repository restoration is handled by DownloadFinalizeWorker AFTER bytes land,
 * ensuring the database is never in an inconsistent state where the model is
 * "restored" but the physical file is still missing.
 *
 * Room does not persist huggingFaceRevision/huggingFacePath/source, so a
 * Room-loaded soft-deleted asset carries them as null/defaults and the URL
 * provider would fall back to the default branch. The persisted catalog
 * retains all three (the pack re-download path already resolves it this way),
 * so the catalog pin is resolved here by sha256 identity and used when the
 * stored metadata lacks it; without a catalog match the stored metadata is
 * used unchanged.
 */
open class ReDownloadModelUseCase
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
        private val downloadWorkScheduler: DownloadWorkSchedulerPort,
        private val resolveModelCatalog: ResolveModelCatalogUseCase,
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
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

            // Room omits revision/path/source (see class KDoc); resolve the
            // persisted catalog pin by sha256+repo+file when available. A
            // catalog failure or miss falls back to the stored metadata.
            val catalog =
                suspendRunCatching { resolveModelCatalog() }
                    .getOrNull()
                    ?.getOrNull()
            val catalogMetadata =
                catalog
                    ?.assets
                    ?.firstOrNull { candidate ->
                        candidate.metadata.sha256 == existingAsset.metadata.sha256 &&
                            candidate.metadata.remoteFileName == existingAsset.metadata.remoteFileName &&
                            candidate.metadata.huggingFaceModelName ==
                            existingAsset.metadata.huggingFaceModelName
                    }?.metadata

            return suspendRunCatching {
                // 2. Build DownloadFileSpec from the soft-deleted asset
                val fileSpec =
                    DownloadFileSpec(
                        remoteFileName = existingAsset.metadata.remoteFileName,
                        localFileName = existingAsset.metadata.localFileName,
                        sha256 = existingAsset.metadata.sha256,
                        sizeInBytes = existingAsset.metadata.sizeInBytes,
                        huggingFaceModelName = existingAsset.metadata.huggingFaceModelName,
                        huggingFacePath =
                            existingAsset.metadata.huggingFacePath?.takeIf { it.isNotBlank() }
                                ?: catalogMetadata?.huggingFacePath?.takeIf { it.isNotBlank() },
                        huggingFaceRevision =
                            existingAsset.metadata.huggingFaceRevision?.takeIf { it.isNotBlank() }
                                ?: catalogMetadata?.huggingFaceRevision?.takeIf { it.isNotBlank() },
                        // Source has no nullable signal (stored default is
                        // HUGGING_FACE), so a catalog match is authoritative.
                        source = (catalogMetadata ?: existingAsset.metadata).source.name,
                        modelFileFormat = existingAsset.metadata.modelFileFormat.name,
                        mmprojRemoteFileName = existingAsset.metadata.mmprojRemoteFileName,
                        mmprojLocalFileName = existingAsset.metadata.mmprojLocalFileName,
                        mmprojSha256 = existingAsset.metadata.mmprojSha256,
                        mmprojSizeInBytes = existingAsset.metadata.mmprojSizeInBytes,
                    )

                // 3. Create a new session ID for progress tracking
                val sessionId = UUID.randomUUID().toString()

                // 4. Build and enqueue the structured request. A soft-deleted
                // asset (no configurations) restores through the restore
                // pipeline; a registered-but-never-downloaded asset already has
                // its configurations, so it downloads through the initialize
                // pipeline packs use — restore would duplicate its presets.
                val isSoftDeleted = existingAsset.configurations.isEmpty()
                val requestKind =
                    if (isSoftDeleted) {
                        DownloadRequestKind.RESTORE_SOFT_DELETED_MODEL
                    } else {
                        DownloadRequestKind.INITIALIZE_MODELS
                    }
                val request =
                    DownloadWorkRequest(
                        files = listOf(fileSpec),
                        sessionId = sessionId,
                        requestKind = requestKind,
                        targetModelId = if (isSoftDeleted) modelId else null,
                        wifiOnly = true,
                    )

                downloadWorkScheduler.enqueue(request)
                resolveOptionalPackId(existingAsset, catalog)?.let { decisionId ->
                    optionalPackDecisionPort.setDecision(decisionId, OptionalPackDecision.CHOSEN)
                }

                // 5. Return session metadata for UI progress tracking
                ScheduledDownload(
                    sessionId = sessionId,
                    requestKind = requestKind,
                    targetModelId = if (isSoftDeleted) modelId else null,
                )
            }
        }
    }
