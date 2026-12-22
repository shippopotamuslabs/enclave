package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncLocalModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncUtilityModelRegistryUseCase
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import kotlinx.coroutines.CancellationException

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class FinalizeDownloadAssetSyncer(
    private val syncLocalModelRegistryUseCase: SyncLocalModelRegistryUseCase,
    private val syncUtilityModelRegistryUseCase: SyncUtilityModelRegistryUseCase,
    private val setDefaultModelUseCase: SetDefaultModelUseCase,
    private val defaultModelRepository: DefaultModelPort,
    private val localModelRepository: LocalModelPort,
    private val qnnPackInstaller: QnnPackInstallerPort,
    private val fileDownloader: FileDownloaderPort,
) {
    internal suspend fun syncMatchingAssets(
        matchingAssets: List<LocalModelAsset>,
        downloadedShas: List<String>,
        modelsDir: ModelDownloadDir,
        onInstallProgress: suspend (String, Long, Long) -> Unit,
    ) {
        val processedUtilityShas = mutableSetOf<String>()
        for (asset in matchingAssets) {
            if (asset.metadata.utilityType != null) {
                if (asset.metadata.sha256 in processedUtilityShas) continue
                syncUtilityAsset(asset, downloadedShas, modelsDir, onInstallProgress)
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

    internal suspend fun syncUtilityAsset(
        asset: LocalModelAsset,
        downloadedShas: List<String>,
        modelsDir: ModelDownloadDir,
        onInstallProgress: suspend (String, Long, Long) -> Unit,
    ) {
        try {
            val shouldPersist =
                when (asset.metadata.utilityType) {
                    UtilityType.SD15_QNN_PACK,
                    UtilityType.SDXL_QNN_PACK,
                    UtilityType.JUGGERNAUT_XL_QNN_PACK,
                    ->
                        installQnnPackIfNeeded(
                            asset = asset,
                            downloadedShas = downloadedShas,
                            modelsDir = modelsDir,
                            onInstallProgress = onInstallProgress,
                        )
                    else -> true
                }
            if (shouldPersist) {
                persistUtilityAsset(asset)
            }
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

    internal suspend fun installQnnPackIfNeeded(
        asset: LocalModelAsset,
        downloadedShas: List<String>,
        modelsDir: ModelDownloadDir,
        onInstallProgress: suspend (String, Long, Long) -> Unit,
    ): Boolean {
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
                fileDownloader.downloadedFileExists(modelsDir, ModelFileName(asset.metadata.localFileName))
            if (!zipOnDisk) {
                return false
            }
            error("QNN pack install failed for ${asset.metadata.localFileName}")
        }
        return installed
    }

    internal suspend fun syncSlotAsset(asset: LocalModelAsset) {
        for (config in asset.configurations) {
            for (modelType in config.defaultAssignments) {
                syncSlotAssignment(modelType = modelType, asset = asset)
            }
        }
    }

    internal suspend fun syncSlotAssignment(
        modelType: ModelType,
        asset: LocalModelAsset,
    ) {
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
                    target = com.browntowndev.enclave.domain.model.config.DefaultModelTarget.Local(resolved.selectedConfig.id),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Per-slot failures are isolated between slots.
        }
    }

    internal suspend fun shouldAssignDefaultForSlot(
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

    internal suspend fun persistUtilityAsset(asset: LocalModelAsset) {
        syncUtilityModelRegistryUseCase.invoke(asset)
    }
}
