package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.config.LocalModelArtifact
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.CatalogFileIdentity
import com.browntowndev.enclave.domain.model.download.JuggernautXlQnnPackCatalog
import com.browntowndev.enclave.domain.model.download.LocalFileNameDisambiguator
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.download.Sd15QnnPackCatalog
import com.browntowndev.enclave.domain.model.download.SdxlQnnPackCatalog
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationPaths
import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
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
        companion object {
            private const val TAG = "ModelFileScanner"
        }

        private fun modelsDirectory(): File = File(externalFilesDirectory.externalFilesDir(), ModelConfig.MODELS_DIR)

        private fun isSafeChildOf(
            child: File,
            parent: File,
        ): Boolean {
            val childCanonical = child.canonicalPath
            val parentCanonical = parent.canonicalPath + File.separator
            return childCanonical.startsWith(parentCanonical)
        }

        private fun getSafeFile(
            parentDir: File,
            filename: String,
        ): File {
            if (filename.isBlank()) {
                throw SecurityException("Filename must not be blank")
            }
            val safeName = File(filename).name
            val resolvedFile = File(parentDir, safeName)
            if (!isSafeChildOf(resolvedFile, parentDir)) {
                throw SecurityException("Resolved path escapes target directory: $filename")
            }
            return resolvedFile
        }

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
                val modelsDir = modelsDirectory()

                if (!modelsDir.exists()) {
                    val created = modelsDir.mkdirs()
                    if (!created && !modelsDir.exists()) {
                        logger.error(TAG, "Failed to create models directory")
                        return@withContext ModelScanResult(
                            missingModels = expectedAssets.toList(),
                            partialDownloads = emptyMap(),
                            allValid = false,
                            directoryError = true,
                        )
                    }
                }

                val missingModels = mutableListOf<LocalModelAsset>()
                val partialDownloads = mutableMapOf<String, Long>()
                val invalidModels = mutableListOf<LocalModelAsset>()
                val localZipInstallModels = mutableListOf<LocalModelAsset>()

                removeOrphanedLegacyCollisionFiles(modelsDir, expectedAssets)

                val qnnUtilityBySha =
                    utilityAssets
                        .mapNotNull { asset ->
                            asset.metadata.utilityType
                                ?.takeIf { it.isQnnZipPack }
                                ?.let { asset.metadata.sha256.lowercase() to it }
                        }.toMap()
                val qnnUtilityByFileName =
                    utilityAssets
                        .mapNotNull { asset ->
                            asset.metadata.utilityType
                                ?.takeIf { it.isQnnZipPack }
                                ?.let { asset.metadata.localFileName.lowercase() to it }
                        }.toMap()

                // Iterate over expected assets (what we want to have)
                for (expectedAsset in expectedAssets) {
                    val outcome = scanExpectedAsset(modelsDir, expectedAsset, qnnUtilityBySha, qnnUtilityByFileName)
                    partialDownloads.putAll(outcome.partialBytes)
                    when {
                        outcome.invalid -> invalidModels.add(expectedAsset)
                        outcome.localZipReady -> localZipInstallModels.add(expectedAsset)
                        outcome.missing -> missingModels.add(expectedAsset)
                    }
                }

                ModelScanResult(
                    // Preserve per-slot assets for shared files so downstream activation can
                    // apply every configuration (VISION / FAST / THINKING, etc.) after one download.
                    missingModels = missingModels.distinct(),
                    partialDownloads = partialDownloads,
                    allValid =
                        missingModels.isEmpty() &&
                            invalidModels.isEmpty() &&
                            partialDownloads.isEmpty() &&
                            localZipInstallModels.isEmpty(),
                    invalidModels = invalidModels.distinct(),
                    localZipInstallModels = localZipInstallModels.distinct(),
                )
            }

        /**
         * Deletes the physical model file from disk for the given local model ID.
         * Called during soft-delete of a local model.
         */
        override suspend fun deleteModelFile(localModelId: LocalModelId) {
            withContext(Dispatchers.IO) {
                val modelsDir = modelsDirectory()

                // Look up the model to get its filename
                val asset = localModelRepository.getAssetById(localModelId)
                val artifacts = asset?.metadata?.requiredArtifacts().orEmpty()

                if (artifacts.isNotEmpty()) {
                    artifacts.forEach { artifact ->
                        val file = getSafeFile(modelsDir, artifact.localFileName)
                        if (file.exists()) {
                            val deleted = file.delete()
                            if (!deleted) {
                                logger.warning(TAG, "Failed to delete model file: ${file.absolutePath}")
                            }
                        }

                        val tempFile = getSafeFile(modelsDir, "${artifact.localFileName}${ModelConfig.TEMP_EXTENSION}")
                        if (tempFile.exists()) {
                            val tempDeleted = tempFile.delete()
                            if (!tempDeleted) {
                                logger.warning(TAG, "Failed to delete temp file: ${tempFile.absolutePath}")
                            }
                        }
                        val metaFile = getSafeFile(modelsDir, "${artifact.localFileName}${ModelConfig.TEMP_META_EXTENSION}")
                        if (metaFile.exists()) {
                            metaFile.delete()
                        }
                    }
                } else {
                    logger.warning(TAG, "Could not find model with ID $localModelId to delete file")
                }
            }
        }

        override suspend fun deleteModelFileByLocalFileName(localFileName: String) {
            withContext(Dispatchers.IO) {
                val modelsDir = modelsDirectory()
                val file = getSafeFile(modelsDir, localFileName)
                if (file.exists()) {
                    val deleted = file.delete()
                    if (!deleted) {
                        logger.warning(TAG, "Failed to delete model file: ${file.absolutePath}")
                    }
                }
                val tempFile = getSafeFile(modelsDir, "${localFileName}${ModelConfig.TEMP_EXTENSION}")
                if (tempFile.exists()) {
                    tempFile.delete()
                }
                val metaFile = getSafeFile(modelsDir, "${localFileName}${ModelConfig.TEMP_META_EXTENSION}")
                if (metaFile.exists()) {
                    metaFile.delete()
                }
            }
        }

        /**
         * Quick scan to check if all models are present.
         * Used for fast path checking without fetching remote config.
         */
        suspend fun quickCheckModelsReady(): Boolean =
            withContext(Dispatchers.IO) {
                val modelsDir = modelsDirectory()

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
                        val file = getSafeFile(modelsDir, filename)
                        file.exists() && file.length() > 0
                    }

                // Also verify no partial .tmp files exist (from failed downloads)
                val noPartialDownloads =
                    requiredFiles.all { filename ->
                        val tempFile = getSafeFile(modelsDir, "$filename${ModelConfig.TEMP_EXTENSION}")
                        !tempFile.exists()
                    }

                allFilesExist && noPartialDownloads
            }

        private data class AssetScanOutcome(
            val missing: Boolean,
            val invalid: Boolean,
            val partialBytes: Map<String, Long>,
            val localZipReady: Boolean = false,
        )

        private fun scanExpectedAsset(
            modelsDir: File,
            expectedAsset: LocalModelAsset,
            qnnUtilityBySha: Map<String, UtilityType>,
            qnnUtilityByFileName: Map<String, UtilityType>,
        ): AssetScanOutcome {
            val qnnType = resolveQnnPackUtilityType(expectedAsset, qnnUtilityBySha, qnnUtilityByFileName)
            if (qnnType != null) {
                return scanQnnPackAsset(modelsDir, expectedAsset, qnnType)
            }
            return scanAssetArtifacts(modelsDir, expectedAsset)
        }

        private fun scanQnnPackAsset(
            modelsDir: File,
            expectedAsset: LocalModelAsset,
            qnnType: UtilityType,
        ): AssetScanOutcome {
            if (areQnnArtifactsPresent(modelsDir, expectedAsset, qnnType)) {
                return AssetScanOutcome(missing = false, invalid = false, partialBytes = emptyMap())
            }
            val zipFilename = expectedAsset.metadata.localFileName
            val zipFile = getSafeFile(modelsDir, zipFilename)
            val tempFile = getSafeFile(modelsDir, "$zipFilename${ModelConfig.TEMP_EXTENSION}")
            if (!tempFile.exists() && zipFile.isFile && zipFile.length() == expectedAsset.metadata.sizeInBytes) {
                logger.debug(TAG, "QNN pack zip $zipFilename is present on disk and ready for local extraction")
                return AssetScanOutcome(
                    missing = false,
                    invalid = false,
                    partialBytes = emptyMap(),
                    localZipReady = true,
                )
            }
            return scanPartialOrMissingZip(modelsDir, expectedAsset)
        }

        private fun scanPartialOrMissingZip(
            modelsDir: File,
            expectedAsset: LocalModelAsset,
        ): AssetScanOutcome {
            val filename = expectedAsset.metadata.localFileName
            val tempFile = getSafeFile(modelsDir, "$filename${ModelConfig.TEMP_EXTENSION}")
            val metaFile = getSafeFile(modelsDir, "$filename${ModelConfig.TEMP_META_EXTENSION}")
            val tempLength = if (tempFile.exists()) tempFile.length() else 0L
            if (tempFile.exists() && tempLength > 0) {
                val artifact = expectedAsset.metadata.requiredArtifacts().firstOrNull()
                if (artifact != null && isValidPartialDownload(metaFile, artifact, tempLength)) {
                    val resumeOffset = DownloadMetaFile.safeResumeOffset(metaFile, tempLength)
                    return AssetScanOutcome(
                        missing = false,
                        invalid = false,
                        partialBytes = mapOf(filename to resumeOffset),
                    )
                }
                tempFile.delete()
                metaFile.delete()
            } else {
                if (tempFile.exists()) tempFile.delete()
                if (metaFile.exists()) metaFile.delete()
            }
            return AssetScanOutcome(missing = true, invalid = false, partialBytes = emptyMap())
        }

        private fun areQnnArtifactsPresent(
            modelsDir: File,
            expectedAsset: LocalModelAsset,
            qnnType: UtilityType,
        ): Boolean =
            when (qnnType) {
                UtilityType.SDXL_QNN_PACK -> {
                    val packDir = File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR)
                    LocalImageGenerationPaths.hasSdxlQnnArtifacts(packDir)
                }
                UtilityType.JUGGERNAUT_XL_QNN_PACK -> {
                    val packDir = File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR)
                    LocalImageGenerationPaths.hasJuggernautXlQnnArtifacts(packDir)
                }
                UtilityType.SD15_QNN_PACK -> {
                    val isCpuVariant =
                        Sd15QnnPackCatalog
                            .variantForAsset(
                                expectedAsset.metadata.sha256,
                                expectedAsset.metadata.localFileName,
                            )?.isCpuMnn == true
                    if (isCpuVariant) {
                        val cpuPackDir = File(modelsDir, LocalImageGenerationPaths.SD15_CPU_SUBDIR)
                        LocalImageGenerationPaths.hasMnnArtifacts(cpuPackDir)
                    } else {
                        val packDir = File(modelsDir, LocalImageGenerationPaths.SD15_QNN_SUBDIR)
                        LocalImageGenerationPaths.hasSd15QnnArtifacts(packDir)
                    }
                }
                else -> false
            }

        private fun resolveQnnPackUtilityType(
            asset: LocalModelAsset,
            qnnUtilityBySha: Map<String, UtilityType>,
            qnnUtilityByFileName: Map<String, UtilityType>,
        ): UtilityType? {
            asset.metadata.utilityType?.let { type ->
                return if (type.isQnnZipPack) type else null
            }
            val shaKey = asset.metadata.sha256.lowercase()
            val fileKey = asset.metadata.localFileName.lowercase()
            return qnnUtilityBySha[shaKey]
                ?: qnnUtilityByFileName[fileKey]
                ?: when {
                    SdxlQnnPackCatalog.variantForAsset(shaKey, fileKey) != null -> UtilityType.SDXL_QNN_PACK
                    JuggernautXlQnnPackCatalog.variantForAsset(shaKey, fileKey) != null ->
                        UtilityType.JUGGERNAUT_XL_QNN_PACK
                    Sd15QnnPackCatalog.variantForAsset(shaKey, fileKey) != null -> UtilityType.SD15_QNN_PACK
                    else -> null
                }
        }

        private fun scanAssetArtifacts(
            modelsDir: File,
            expectedAsset: LocalModelAsset,
        ): AssetScanOutcome {
            var assetMissing = false
            var assetInvalid = false
            val partialBytes = mutableMapOf<String, Long>()
            expectedAsset.metadata.requiredArtifacts().forEach { artifact ->
                val filename = artifact.localFileName
                val file = getSafeFile(modelsDir, filename)
                val tempFile = getSafeFile(modelsDir, "${filename}${ModelConfig.TEMP_EXTENSION}")
                val metaFile = getSafeFile(modelsDir, "${filename}${ModelConfig.TEMP_META_EXTENSION}")

                val fileExists = file.exists()
                val tempExists = tempFile.exists()
                val tempLength = if (tempExists) tempFile.length() else 0L

                when {
                    tempExists && tempLength > 0 -> {
                        val isValidPartial = isValidPartialDownload(metaFile, artifact, tempLength)
                        if (isValidPartial) {
                            partialBytes[filename] = DownloadMetaFile.safeResumeOffset(metaFile, tempLength)
                            logger.debug(TAG, "Model artifact $filename has valid partial download")
                        } else {
                            logger.warning(TAG, "Model artifact $filename has invalid/stale partial download. Deleting.")
                            tempFile.delete()
                            metaFile.delete()
                            assetMissing = true
                        }
                    }
                    fileExists && file.length() == artifact.sizeInBytes -> {
                        logger.debug(TAG, "Model artifact $filename is valid (size matches)")
                    }
                    fileExists -> {
                        assetInvalid = true
                        logger.warning(
                            TAG,
                            "Model artifact $filename has size mismatch! " +
                                "Expected: ${artifact.sizeInBytes}, Actual: ${file.length()}. Will re-download.",
                        )
                    }
                    else -> {
                        assetMissing = true
                        logger.debug(TAG, "Model artifact $filename is missing")
                        if (tempExists) {
                            tempFile.delete()
                        }
                        if (metaFile.exists()) {
                            metaFile.delete()
                        }
                    }
                }
            }
            return AssetScanOutcome(
                missing = assetMissing,
                invalid = assetInvalid,
                partialBytes = partialBytes,
            )
        }

        private fun removeOrphanedLegacyCollisionFiles(
            modelsDir: File,
            expectedAssets: List<LocalModelAsset>,
        ) {
            val catalogIdentities =
                expectedAssets.map { asset ->
                    CatalogFileIdentity(
                        fileName = asset.metadata.remoteFileName,
                        sha256 = asset.metadata.sha256,
                        huggingFacePath = asset.metadata.huggingFacePath,
                        utilityType = asset.metadata.utilityType,
                    )
                }
            LocalFileNameDisambiguator.orphanedLegacyFilenames(catalogIdentities).forEach { legacyFileName ->
                val legacyFile = getSafeFile(modelsDir, legacyFileName)
                if (!legacyFile.exists()) {
                    return@forEach
                }
                logger.info(TAG, "Removing orphaned legacy collision file: $legacyFileName")
                legacyFile.delete()
                getSafeFile(modelsDir, "${legacyFileName}${ModelConfig.TEMP_EXTENSION}").delete()
                getSafeFile(modelsDir, "${legacyFileName}${ModelConfig.TEMP_META_EXTENSION}").delete()
            }
        }

        private fun isValidPartialDownload(
            metaFile: File,
            artifact: LocalModelArtifact,
            tempLength: Long,
        ): Boolean {
            val meta = DownloadMetaFile.readOrNull(metaFile) ?: return false
            val resumeOffset = DownloadMetaFile.safeResumeOffset(metaFile, tempLength)
            return meta.expectedSizeBytes == artifact.sizeInBytes &&
                meta.expectedSha256 == artifact.sha256 &&
                resumeOffset in 1 until meta.expectedSizeBytes
        }
    }
