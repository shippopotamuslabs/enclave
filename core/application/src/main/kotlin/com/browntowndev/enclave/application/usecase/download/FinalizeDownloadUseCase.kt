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
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.Sd15QnnPackCatalog
import com.browntowndev.enclave.domain.model.download.SdxlQnnPackCatalog
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Finalizes a completed download (ENC-521): activates downloaded slots,
 * installs QNN packs, restores soft-deleted presets, and triggers
 * embedding regeneration. Driving workers own input parsing,
 * foreground/progress mechanics, and Result mapping.
 */
class FinalizeDownloadUseCase
    // ENC-943 (LongParameterList, 10 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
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

        companion object {
            /** Prefix of the missing-input failure text this use case produces. */
            const val MISSING_REQUIRED_INPUT_MESSAGE_MARKER = "Missing required input"

            /** Prefix of the asset-not-found failure text this use case produces. */
            const val ASSET_NOT_FOUND_MESSAGE_MARKER = "Asset not found"
        }

        enum class CatalogSource {
            REMOTE_WITH_RETRY,
            PERSISTED_LOCAL_ONLY,
        }

        sealed interface Outcome {
            data object Success : Outcome

            /**
             * Retryable failure carrying the fetch failure [message] and
             * [cause] so driving workers can classify telemetry by the
             * real cause instead of a blanket UNKNOWN (ENC-834).
             */
            data class Retry(
                val message: String,
                val cause: Throwable? = null,
            ) : Outcome

            data class Failure(
                val message: String,
                val cause: Throwable? = null,
            ) : Outcome
        }

        private val assetSyncer =
            FinalizeDownloadAssetSyncer(
                syncLocalModelRegistryUseCase = syncLocalModelRegistryUseCase,
                syncUtilityModelRegistryUseCase = syncUtilityModelRegistryUseCase,
                setDefaultModelUseCase = setDefaultModelUseCase,
                defaultModelRepository = defaultModelRepository,
                localModelRepository = localModelRepository,
                qnnPackInstaller = qnnPackInstaller,
                fileDownloader = fileDownloader,
            )

        // ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        suspend operator fun invoke(
            requestKind: RequestKind,
            downloadedShas: List<String>,
            targetModelId: LocalModelId?,
            modelsDir: ModelDownloadDir,
            runAttemptCount: Int,
            catalogSource: CatalogSource = CatalogSource.REMOTE_WITH_RETRY,
            onInstallProgress: suspend (
                displayName: String,
                bytesExtracted: Long,
                totalBytes: Long,
            ) -> Unit = { _, _, _ -> },
        ): Outcome =
            try {
                when (requestKind) {
                    RequestKind.INITIALIZE ->
                        handleInitializeModels(
                            downloadedShas = downloadedShas,
                            modelsDir = modelsDir,
                            runAttemptCount = runAttemptCount,
                            catalogSource = catalogSource,
                            onInstallProgress = onInstallProgress,
                        )
                    RequestKind.RESTORE ->
                        handleRestoreSoftDeletedModel(downloadedShas, targetModelId, runAttemptCount)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Outcome.Failure(
                    message =
                        when (requestKind) {
                            RequestKind.INITIALIZE -> "Initialization failed: ${e.message}"
                            RequestKind.RESTORE -> "Restore failed: ${e.message}"
                        },
                    cause = e,
                )
            }

        private suspend fun handleInitializeModels(
            downloadedShas: List<String>,
            modelsDir: ModelDownloadDir,
            runAttemptCount: Int,
            catalogSource: CatalogSource,
            onInstallProgress: suspend (String, Long, Long) -> Unit,
        ): Outcome {
            val remoteConfigResult =
                when (catalogSource) {
                    CatalogSource.PERSISTED_LOCAL_ONLY ->
                        modelConfigFetcher.getPersistedParsedCatalog().map { it.assets }
                    CatalogSource.REMOTE_WITH_RETRY ->
                        modelConfigFetcher.fetchRemoteConfig()
                }
            if (remoteConfigResult.isFailure) {
                val cause = remoteConfigResult.exceptionOrNull()
                return when (catalogSource) {
                    CatalogSource.PERSISTED_LOCAL_ONLY ->
                        Outcome.Failure(
                            message = cause?.message ?: "No persisted model catalog available for local install",
                            cause = cause,
                        )
                    CatalogSource.REMOTE_WITH_RETRY ->
                        remoteConfigFailureOutcome(cause, runAttemptCount)
                }
            }

            val remoteConfig = remoteConfigResult.getOrNull() ?: emptyList()
            val matchingAssets = resolveMatchingAssets(remoteConfig, downloadedShas)
            assetSyncer.syncMatchingAssets(matchingAssets, downloadedShas, modelsDir, onInstallProgress)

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
                return Outcome.Failure("$MISSING_REQUIRED_INPUT_MESSAGE_MARKER for restore: target model id")
            }
            val softDeletedAsset =
                localModelRepository.getAssetById(targetModelId)
                    ?: return Outcome.Failure("$ASSET_NOT_FOUND_MESSAGE_MARKER: $targetModelId")

            val remoteConfigResult = modelConfigFetcher.fetchRemoteConfig()
            if (remoteConfigResult.isFailure) {
                return remoteConfigFailureOutcome(remoteConfigResult.exceptionOrNull(), runAttemptCount)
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

    }
