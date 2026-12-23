package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.config.LocalModelArtifact
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.AssetScanOutcome
import com.browntowndev.enclave.domain.model.download.CatalogFileIdentity
import com.browntowndev.enclave.domain.model.download.LocalFileNameDisambiguator
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelScanClassifier
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.download.QnnPackResolution
import com.browntowndev.enclave.domain.model.download.QnnPackUtilityLookup
import com.browntowndev.enclave.domain.model.inference.ModelType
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

                removeOrphanedLegacyCollisionFiles(modelsDir, expectedAssets)

                val qnnUtilityLookup = QnnPackResolution.buildUtilityLookup(utilityAssets)
                val outcomes =
                    expectedAssets.map { expectedAsset ->
                        expectedAsset to scanExpectedAsset(modelsDir, expectedAsset, qnnUtilityLookup)
                    }
                ModelScanClassifier.aggregate(outcomes)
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
                        deleteArtifactFileSet(modelsDir = modelsDir, localFileName = artifact.localFileName)
                    }
                } else {
                    logger.warning(TAG, "Could not find model with ID $localModelId to delete file")
                }
            }
        }

        private fun deleteArtifactFileSet(
            modelsDir: File,
            localFileName: String,
        ) {
            deleteFileWithWarning(modelsDir = modelsDir, fileName = localFileName, failureLabel = "model file")
            deleteFileWithWarning(
                modelsDir = modelsDir,
                fileName = "$localFileName${ModelConfig.TEMP_EXTENSION}",
                failureLabel = "temp file",
            )
            deleteMetaFileQuietly(modelsDir = modelsDir, localFileName = localFileName)
        }

        private fun deleteFileWithWarning(
            modelsDir: File,
            fileName: String,
            failureLabel: String,
        ) {
            val file = getSafeFile(modelsDir, fileName)
            if (!file.exists()) return
            val deleted = file.delete()
            if (!deleted) {
                logger.warning(TAG, "Failed to delete $failureLabel: ${file.absolutePath}")
            }
        }

        private fun deleteMetaFileQuietly(
            modelsDir: File,
            localFileName: String,
        ) {
            val metaFile = getSafeFile(modelsDir, "$localFileName${ModelConfig.TEMP_META_EXTENSION}")
            if (metaFile.exists()) {
                metaFile.delete()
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

        private fun scanExpectedAsset(
            modelsDir: File,
            expectedAsset: LocalModelAsset,
            qnnUtilityLookup: QnnPackUtilityLookup,
        ): AssetScanOutcome {
            val qnnType = QnnPackResolution.resolveUtilityType(expectedAsset, qnnUtilityLookup)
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
            val artifactsPresent =
                QnnPackResolution.areArtifactsPresent(
                    modelsDir = modelsDir,
                    qnnType = qnnType,
                    isSd15CpuVariant = QnnPackResolution.isSd15CpuAsset(expectedAsset),
                )
            val zipOutcome =
                if (artifactsPresent) {
                    AssetScanOutcome(missing = false, invalid = false)
                } else {
                    scanAssetArtifacts(modelsDir, expectedAsset)
                }
            val classified =
                ModelScanClassifier.classifyQnnZipOutcome(
                    artifactsPresent = artifactsPresent,
                    zipArtifactOutcome = zipOutcome,
                ) {
                    val zipFile = getSafeFile(modelsDir, expectedAsset.metadata.localFileName)
                    runCatching {
                        zipFile
                            .sha256Hex()
                            .equals(expectedAsset.metadata.sha256, ignoreCase = true)
                    }.getOrDefault(false)
                }
            if (classified.localZipReady) {
                logger.debug(
                    TAG,
                    "QNN pack zip ${expectedAsset.metadata.localFileName} is present and SHA-verified for local extraction",
                )
            } else if (!artifactsPresent && zipOutcome.isCompleteArtifact && classified.invalid) {
                logger.warning(
                    TAG,
                    "QNN pack zip ${expectedAsset.metadata.localFileName} failed SHA-256 verification; marking invalid for re-download.",
                )
            }
            return classified
        }

        private data class ArtifactScanResult(
            val missing: Boolean = false,
            val invalid: Boolean = false,
            val partialBytes: Long? = null,
        )

        private fun scanAssetArtifacts(
            modelsDir: File,
            expectedAsset: LocalModelAsset,
        ): AssetScanOutcome {
            var assetMissing = false
            var assetInvalid = false
            val partialBytes = mutableMapOf<String, Long>()
            expectedAsset.metadata.requiredArtifacts().forEach { artifact ->
                val result = scanArtifact(modelsDir = modelsDir, artifact = artifact)
                if (result.missing) assetMissing = true
                if (result.invalid) assetInvalid = true
                result.partialBytes?.let { partialBytes[artifact.localFileName] = it }
            }
            return AssetScanOutcome(
                missing = assetMissing,
                invalid = assetInvalid,
                partialBytes = partialBytes,
            )
        }

        private fun scanArtifact(
            modelsDir: File,
            artifact: LocalModelArtifact,
        ): ArtifactScanResult {
            val filename = artifact.localFileName
            val file = getSafeFile(modelsDir, filename)
            val tempFile = getSafeFile(modelsDir, "${filename}${ModelConfig.TEMP_EXTENSION}")
            val metaFile = getSafeFile(modelsDir, "${filename}${ModelConfig.TEMP_META_EXTENSION}")

            val fileExists = file.exists()
            val tempExists = tempFile.exists()
            val tempLength = if (tempExists) tempFile.length() else 0L

            return when {
                tempExists && tempLength > 0 -> scanPartialArtifact(
                    artifact = artifact,
                    tempFile = tempFile,
                    metaFile = metaFile,
                    tempLength = tempLength,
                )
                fileExists && file.length() == artifact.sizeInBytes -> {
                    logger.debug(TAG, "Model artifact $filename is valid (size matches)")
                    ArtifactScanResult()
                }
                fileExists -> {
                    logger.warning(
                        TAG,
                        "Model artifact $filename has size mismatch! " +
                            "Expected: ${artifact.sizeInBytes}, Actual: ${file.length()}. Will re-download.",
                    )
                    ArtifactScanResult(invalid = true)
                }
                else -> scanMissingArtifact(
                    tempFile = tempFile,
                    metaFile = metaFile,
                    filename = filename,
                    tempExists = tempExists,
                )
            }
        }

        private fun scanPartialArtifact(
            artifact: LocalModelArtifact,
            tempFile: File,
            metaFile: File,
            tempLength: Long,
        ): ArtifactScanResult {
            val filename = artifact.localFileName
            val meta = DownloadMetaFile.readOrNull(metaFile)
            val resumeOffset = DownloadMetaFile.safeResumeOffset(metaFile, tempLength)
            val isValidPartial =
                meta != null &&
                    ModelScanClassifier.isValidPartialDownload(
                        metaExpectedSizeBytes = meta.expectedSizeBytes,
                        metaExpectedSha256 = meta.expectedSha256,
                        artifact = artifact,
                        resumeOffset = resumeOffset,
                    )
            return if (isValidPartial) {
                logger.debug(TAG, "Model artifact $filename has valid partial download")
                ArtifactScanResult(partialBytes = resumeOffset)
            } else {
                logger.warning(TAG, "Model artifact $filename has invalid/stale partial download. Deleting.")
                tempFile.delete()
                metaFile.delete()
                ArtifactScanResult(missing = true)
            }
        }

        private fun scanMissingArtifact(
            tempFile: File,
            metaFile: File,
            filename: String,
            tempExists: Boolean,
        ): ArtifactScanResult {
            logger.debug(TAG, "Model artifact $filename is missing")
            if (tempExists) {
                tempFile.delete()
            }
            if (metaFile.exists()) {
                metaFile.delete()
            }
            return ArtifactScanResult(missing = true)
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
    }
