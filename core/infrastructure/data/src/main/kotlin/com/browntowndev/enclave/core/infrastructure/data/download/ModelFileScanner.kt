package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.download.ModelScanClassifier
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.download.QnnPackResolution
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ModelFileScanner
    @Inject
    constructor(
        private val externalFilesDirectory: ExternalFilesDirectoryPort,
        private val localModelRepository: LocalModelPort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val logger: LoggingPort,
    ) : ModelFileScannerPort {
        private val delegate = ModelFileScannerDelegate(externalFilesDirectory = externalFilesDirectory, logger = logger)
        private val scanDelegate = ModelFileScannerScanDelegate(logger = logger, delegate = delegate)

        /**
         * Scan the models directory and create it if it doesn't exist.
         * Validates expected models against physical files on disk (existence and size).
         *
         * @param expectedModels Map of model types to assets expected from remote config (from cache)
         */
        override suspend fun scanAndCreateDirIfNotExist(
            expectedModels: Map<ModelType, LocalModelAsset>,
            utilityAssets: List<LocalModelAsset>,
        ): ModelScanResult =
            withContext(Dispatchers.IO) {
                val expectedAssets = expectedModels.values + utilityAssets
                val modelsDir = delegate.modelsDirectory()

                if (!modelsDir.exists()) {
                    val created = modelsDir.mkdirs()
                    if (!created && !modelsDir.exists()) {
                        logger.error(MODEL_FILE_SCANNER_TAG, "Failed to create models directory")
                        return@withContext ModelScanResult(
                            missingModels = expectedAssets.toList(),
                            partialDownloads = emptyMap(),
                            allValid = false,
                            directoryError = true,
                        )
                    }
                }

                scanDelegate.removeOrphanedLegacyCollisionFiles(modelsDir, expectedAssets)

                val qnnUtilityLookup = QnnPackResolution.buildUtilityLookup(utilityAssets)
                val outcomes =
                    expectedAssets.map { expectedAsset ->
                        expectedAsset to scanDelegate.scanExpectedAsset(modelsDir, expectedAsset, qnnUtilityLookup)
                    }
                ModelScanClassifier.aggregate(outcomes)
            }

        /**
         * Deletes the physical model file from disk for the given local model ID.
         * Called during soft-delete of a local model.
         */
        override suspend fun deleteModelFile(localModelId: LocalModelId) {
            withContext(Dispatchers.IO) {
                val modelsDir = delegate.modelsDirectory()

                // Look up the model to get its filename
                val asset = localModelRepository.getAssetById(localModelId)
                val artifacts = asset?.metadata?.requiredArtifacts().orEmpty()

                if (artifacts.isNotEmpty()) {
                    artifacts.forEach { artifact ->
                        delegate.deleteArtifactFileSet(modelsDir = modelsDir, localFileName = artifact.localFileName)
                    }
                } else {
                    logger.warning(MODEL_FILE_SCANNER_TAG, "Could not find model with ID $localModelId to delete file")
                }
            }
        }

        override suspend fun deleteModelFileByLocalFileName(localFileName: ModelFileName) {
            withContext(Dispatchers.IO) {
                val modelsDir = delegate.modelsDirectory()
                // By-name path stays quiet on temp deletion, as before; the
                // by-id path (quietTempDeletion defaults false) keeps warning.
                delegate.deleteArtifactFileSet(
                    modelsDir = modelsDir,
                    localFileName = localFileName.raw,
                    quietTempDeletion = true,
                )
            }
        }

        /**
         * Quick scan to check if all models are present.
         * Used for fast path checking without fetching remote config.
         */
        suspend fun quickCheckModelsReady(): Boolean =
            withContext(Dispatchers.IO) {
                val modelsDir = delegate.modelsDirectory()

                // Get dynamic filenames from registry
                val assetsByType =
                    ModelType.entries.associateWith { modelType ->
                        val config = activeModelProvider.getActiveConfiguration(modelType)
                        if (config != null && config.isLocal) {
                            localModelRepository.getAssetByConfigId(config.id as LocalModelConfigurationId)
                        } else {
                            null
                        }
                    }

                // Check for model files - use localFileName from config
                val requiredFiles =
                    assetsByType.values
                        .filterNotNull()
                        .flatMap { asset -> asset.metadata.requiredArtifacts().map { artifact -> artifact.localFileName } }
                        .distinct()

                if (requiredFiles.isEmpty()) {
                    throw IllegalStateException(
                        "No models configured. This is a bug - models must be configured before " +
                            "quickCheckModelsReady is called.",
                    )
                }

                // First check that all required files exist with content
                val allFilesExist =
                    requiredFiles.all { filename ->
                        val file = delegate.getSafeFile(modelsDir, filename)
                        file.exists() && file.length() > 0
                    }

                // Also verify no partial .tmp files exist (from failed downloads)
                val noPartialDownloads =
                    requiredFiles.all { filename ->
                        val tempFile = delegate.getSafeFile(modelsDir, "$filename${ModelConfig.TEMP_EXTENSION}")
                        !tempFile.exists()
                    }

                allFilesExist && noPartialDownloads
            }
    }
