package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncLocalModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncUtilityModelRegistryUseCase
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.JuggernautXlQnnPackCatalog
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.Sd15QnnPackCatalog
import com.browntowndev.enclave.domain.model.download.SdxlQnnPackCatalog
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Finalizes a completed download (ENC-521): activates downloaded slots,
 * installs QNN packs, restores soft-deleted presets, and triggers
 * embedding regeneration. Driving workers own input parsing,
 * foreground/progress mechanics, and Result mapping.
 */
class FinalizeDownloadUseCase
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
        private val modelConfigFetcher: ModelConfigFetcherPort,
        private val syncLocalModelRegistryUseCase: SyncLocalModelRegistryUseCase,
        private val syncUtilityModelRegistryUseCase: SyncUtilityModelRegistryUseCase,
        private val setDefaultModelUseCase: SetDefaultModelUseCase,
        private val defaultModelRepository: DefaultModelPort,
        private val qnnPackInstaller: QnnPackInstallerPort,
        private val resolveSd15QnnPackCatalogAssetUseCase: ResolveSd15QnnPackCatalogAssetUseCase,
        private val embeddingRegenerationEnqueuePort: EmbeddingRegenerationEnqueuePort,
        private val fileDownloader: FileDownloaderPort,
    ) {
        enum class RequestKind {
            INITIALIZE,
            RESTORE,
        }

        sealed interface Outcome {
            data object Success : Outcome

            data object Retry : Outcome

            data class Failure(
                val message: String,
            ) : Outcome
        }

        suspend operator fun invoke(
            requestKind: RequestKind,
            downloadedShas: List<String>,
            targetModelId: LocalModelId?,
            modelsDirPath: String,
            runAttemptCount: Int,
            onInstallProgress: suspend (
                displayName: String,
                bytesExtracted: Long,
                totalBytes: Long,
            ) -> Unit = { _, _, _ -> },
        ): Outcome =
            try {
                when (requestKind) {
                    RequestKind.INITIALIZE ->
                        handleInitializeModels(downloadedShas, modelsDirPath, runAttemptCount, onInstallProgress)
                    RequestKind.RESTORE ->
                        handleRestoreSoftDeletedModel(downloadedShas, targetModelId, runAttemptCount)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Outcome.Failure(
                    when (requestKind) {
                        RequestKind.INITIALIZE -> "Initialization failed: ${e.message}"
                        RequestKind.RESTORE -> "Restore failed: ${e.message}"
                    },
                )
            }

        private fun shouldRetry(runAttemptCount: Int): Boolean = runAttemptCount < ModelConfig.MAX_RETRY_ATTEMPTS

        private suspend fun handleInitializeModels(
            downloadedShas: List<String>,
            modelsDirPath: String,
            runAttemptCount: Int,
            onInstallProgress: suspend (String, Long, Long) -> Unit,
        ): Outcome {
            val remoteConfigResult = modelConfigFetcher.fetchRemoteConfig()
            if (remoteConfigResult.isFailure) {
                val error = remoteConfigResult.exceptionOrNull()?.message ?: "Failed to fetch remote config"
                return if (shouldRetry(runAttemptCount)) {
                    Outcome.Retry
                } else {
                    Outcome.Failure("Failed to fetch remote config after ${runAttemptCount + 1} attempts: $error")
                }
            }

            val remoteConfig = remoteConfigResult.getOrNull() ?: emptyList()
            val matchingAssets = resolveMatchingAssets(remoteConfig, downloadedShas)
            syncMatchingAssets(matchingAssets, downloadedShas, modelsDirPath, onInstallProgress)

            val hasEmbeddingModel =
                matchingAssets.any {
                    it.metadata.utilityType == UtilityType.ONNX_MODEL || it.metadata.utilityType == UtilityType.ONNX_VOCAB
                }
            if (hasEmbeddingModel) {
                embeddingRegenerationEnqueuePort.enqueueFullRegeneration()
            }
            return Outcome.Success
        }

        private suspend fun handleRestoreSoftDeletedModel(
            downloadedShas: List<String>,
            targetModelId: LocalModelId?,
            runAttemptCount: Int,
        ): Outcome {
            if (targetModelId == null) {
                return Outcome.Failure("Missing required input for restore: target model id")
            }
            val softDeletedAsset =
                localModelRepository.getAssetById(targetModelId)
                    ?: return Outcome.Failure("Asset not found: $targetModelId")

            val remoteConfigResult = modelConfigFetcher.fetchRemoteConfig()
            if (remoteConfigResult.isFailure) {
                val error = remoteConfigResult.exceptionOrNull()?.message ?: "Failed to fetch remote config"
                return if (shouldRetry(runAttemptCount)) {
                    Outcome.Retry
                } else {
                    Outcome.Failure("Failed to fetch remote config after ${runAttemptCount + 1} attempts: $error")
                }
            }

            val remoteConfig = remoteConfigResult.getOrNull() ?: emptyList()
            val matchingAssets =
                remoteConfig.filter { asset ->
                    asset.metadata.sha256 in downloadedShas
                }
            val assetToRestore =
                matchingAssets.find {
                    it.metadata.sha256 == softDeletedAsset.metadata.sha256
                } ?: softDeletedAsset

            val rebuiltConfigs =
                assetToRestore.configurations
                    .filter { it.isSystemPreset }
                    .map { config ->
                        config.copy(
                            id = LocalModelConfigurationId(""),
                            localModelId = targetModelId,
                        )
                    }

            if (rebuiltConfigs.isEmpty()) {
                return Outcome.Success
            }

            localModelRepository.restoreSoftDeletedModel(targetModelId, rebuiltConfigs)

            if (assetToRestore.metadata.utilityType == UtilityType.ONNX_MODEL ||
                assetToRestore.metadata.utilityType == UtilityType.ONNX_VOCAB
            ) {
                embeddingRegenerationEnqueuePort.enqueueFullRegeneration()
            }
            return Outcome.Success
        }

        private fun resolveMatchingAssets(
            remoteConfig: List<LocalModelAsset>,
            downloadedShas: List<String>,
        ): List<LocalModelAsset> =
            remoteConfig
                .filter { asset ->
                    asset.metadata.sha256 in downloadedShas ||
                        (
                            asset.metadata.utilityType == UtilityType.SD15_QNN_PACK &&
                                downloadedShas.any { sha -> Sd15QnnPackCatalog.findBySha256(sha) != null }
                        ) ||
                        (
                            asset.metadata.utilityType == UtilityType.SDXL_QNN_PACK &&
                                downloadedShas.any { sha -> SdxlQnnPackCatalog.findBySha256(sha) != null }
                        ) ||
                        (
                            asset.metadata.utilityType == UtilityType.JUGGERNAUT_XL_QNN_PACK &&
                                downloadedShas.any { sha -> JuggernautXlQnnPackCatalog.findBySha256(sha) != null }
                        )
                }.map { asset ->
                    when (asset.metadata.utilityType) {
                        UtilityType.SD15_QNN_PACK -> {
                            val variant =
                                downloadedShas.firstNotNullOfOrNull { sha ->
                                    Sd15QnnPackCatalog.findBySha256(sha)
                                }
                            if (variant != null) {
                                resolveSd15QnnPackCatalogAssetUseCase.applyVariant(asset, variant)
                            } else {
                                asset
                            }
                        }
                        else -> asset
                    }
                }

        private suspend fun syncMatchingAssets(
            matchingAssets: List<LocalModelAsset>,
            downloadedShas: List<String>,
            modelsDirPath: String,
            onInstallProgress: suspend (String, Long, Long) -> Unit,
        ) {
            val processedUtilityShas = mutableSetOf<String>()
            for (asset in matchingAssets) {
                if (asset.metadata.utilityType != null) {
                    if (asset.metadata.sha256 in processedUtilityShas) continue
                    syncUtilityAsset(asset, downloadedShas, modelsDirPath, onInstallProgress)
                    processedUtilityShas += asset.metadata.sha256
                }
            }
            val processedSlotShas = mutableSetOf<String>()
            for (asset in matchingAssets) {
                if (asset.metadata.utilityType == null && asset.metadata.sha256 !in processedSlotShas) {
                    syncSlotAsset(asset)
                    processedSlotShas += asset.metadata.sha256
                }
            }
        }

        private suspend fun syncUtilityAsset(
            asset: LocalModelAsset,
            downloadedShas: List<String>,
            modelsDirPath: String,
            onInstallProgress: suspend (String, Long, Long) -> Unit,
        ) {
            try {
                when (asset.metadata.utilityType) {
                    UtilityType.SD15_QNN_PACK,
                    UtilityType.SDXL_QNN_PACK,
                    UtilityType.JUGGERNAUT_XL_QNN_PACK,
                    -> {
                        val requiresInstall = asset.metadata.sha256 in downloadedShas
                        val installed =
                            qnnPackInstaller.installIfNeeded(
                                asset.metadata,
                                progressListener = { bytesExtracted, totalBytes ->
                                    onInstallProgress(asset.metadata.displayName, bytesExtracted, totalBytes)
                                },
                            )
                        if (requiresInstall && !installed) {
                            val zipOnDisk =
                                fileDownloader.downloadedFileExists(modelsDirPath, asset.metadata.localFileName)
                            if (!zipOnDisk) {
                                return
                            }
                            error("QNN pack install failed for ${asset.metadata.localFileName}")
                        }
                        if (!installed) {
                            return
                        }
                    }
                    else -> Unit
                }
                persistUtilityAsset(asset)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (
                    asset.metadata.utilityType in
                    setOf(
                        UtilityType.SD15_QNN_PACK,
                        UtilityType.SDXL_QNN_PACK,
                        UtilityType.JUGGERNAUT_XL_QNN_PACK,
                    ) &&
                    asset.metadata.sha256 in downloadedShas
                ) {
                    throw e
                }
            }
        }

        private suspend fun syncSlotAsset(asset: LocalModelAsset) {
            for (config in asset.configurations) {
                for (modelType in config.defaultAssignments) {
                    try {
                        val resolved =
                            syncLocalModelRegistryUseCase.invoke(
                                modelType,
                                asset,
                                assignAsDefault = false,
                            )
                        if (shouldAssignDefaultForSlot(modelType, asset)) {
                            // Per-slot outcome is intentionally not surfaced here;
                            // a rejected assignment leaves the slot unchanged.
                            setDefaultModelUseCase(
                                modelType = modelType,
                                localConfigId = resolved.selectedConfig.id,
                                apiConfigId = null,
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Per-slot failures are isolated between slots.
                    }
                }
            }
        }

        private suspend fun shouldAssignDefaultForSlot(
            modelType: ModelType,
            incomingAsset: LocalModelAsset,
        ): Boolean {
            val existing = defaultModelRepository.getDefault(modelType) ?: return true
            if (modelType != ModelType.IMAGE_GENERATION) {
                return false
            }
            val existingConfigId = existing.localConfigId ?: return false
            val existingModelId =
                localModelRepository
                    .getAssetByConfigId(existingConfigId)
                    ?.let { LocalImageGenerationModelRegistry.descriptorFor(it)?.id }
            val incomingModelId = LocalImageGenerationModelRegistry.descriptorFor(incomingAsset)?.id
            return LocalImageGenerationModelRegistry.imageGenerationSlotPriority(incomingModelId) >
                LocalImageGenerationModelRegistry.imageGenerationSlotPriority(existingModelId)
        }

        private suspend fun persistUtilityAsset(asset: LocalModelAsset) {
            syncUtilityModelRegistryUseCase.invoke(asset)
        }
    }
