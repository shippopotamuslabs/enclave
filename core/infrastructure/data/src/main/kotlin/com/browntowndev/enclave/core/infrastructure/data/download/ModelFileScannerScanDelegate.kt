package com.browntowndev.enclave.core.infrastructure.data.download
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelArtifact
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.AssetScanOutcome
import com.browntowndev.enclave.domain.model.download.CatalogFileIdentity
import com.browntowndev.enclave.domain.model.download.LocalFileNameDisambiguator
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelScanClassifier
import com.browntowndev.enclave.domain.model.download.QnnPackResolution
import com.browntowndev.enclave.domain.model.download.QnnPackUtilityLookup
import java.io.File

internal class ModelFileScannerScanDelegate(
    private val logger: LoggingPort,
    private val delegate: ModelFileScannerDelegate,
) {
    internal data class ArtifactScanResult(
        val missing: Boolean = false,
        val invalid: Boolean = false,
        val partialBytes: Long? = null,
    )

    fun scanExpectedAsset(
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

    fun scanQnnPackAsset(
        modelsDir: File,
        expectedAsset: LocalModelAsset,
        qnnType: UtilityType,
    ): AssetScanOutcome {
        val artifactsPresent =
            LocalImageGenerationPaths.areArtifactsPresent(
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
                zipArtifactLocalFileName = expectedAsset.metadata.localFileName,
            ) {
                val zipFile = delegate.getSafeFile(modelsDir, expectedAsset.metadata.localFileName)
                runCatching {
                    zipFile
                        .sha256Hex()
                        .equals(expectedAsset.metadata.sha256, ignoreCase = true)
                }.getOrDefault(false)
            }
        if (classified.localZipReady) {
            logger.debug(
                MODEL_FILE_SCANNER_TAG,
                "QNN pack zip ${expectedAsset.metadata.localFileName} is present and SHA-verified for local extraction",
            )
        } else if (!artifactsPresent && zipOutcome.isCompleteArtifact && classified.invalid) {
            logger.warning(
                MODEL_FILE_SCANNER_TAG,
                "QNN pack zip ${expectedAsset.metadata.localFileName} failed SHA-256 verification; marking invalid for re-download.",
            )
        }
        return classified
    }

    fun scanAssetArtifacts(
        modelsDir: File,
        expectedAsset: LocalModelAsset,
    ): AssetScanOutcome {
        var assetMissing = false
        var assetInvalid = false
        val partialBytes = mutableMapOf<String, Long>()
        val missingOrInvalidArtifactFileNames = mutableListOf<String>()
        expectedAsset.metadata.requiredArtifacts().forEach { artifact ->
            val result = scanArtifact(modelsDir = modelsDir, artifact = artifact)
            if (result.missing) assetMissing = true
            if (result.invalid) assetInvalid = true
            if (result.missing || result.invalid) {
                missingOrInvalidArtifactFileNames.add(artifact.localFileName)
            }
            result.partialBytes?.let { partialBytes[artifact.localFileName] = it }
        }
        return AssetScanOutcome(
            missing = assetMissing,
            invalid = assetInvalid,
            partialBytes = partialBytes,
            missingOrInvalidArtifactFileNames = missingOrInvalidArtifactFileNames.distinct(),
        )
    }

    fun scanArtifact(
        modelsDir: File,
        artifact: LocalModelArtifact,
    ): ArtifactScanResult {
        val filename = artifact.localFileName
        val file = delegate.getSafeFile(modelsDir, filename)
        val tempFile = delegate.getSafeFile(modelsDir, "${filename}${ModelConfig.TEMP_EXTENSION}")
        val metaFile = delegate.getSafeFile(modelsDir, "${filename}${ModelConfig.TEMP_META_EXTENSION}")

        val fileExists = file.exists()
        val tempExists = tempFile.exists()
        val tempLength = if (tempExists) tempFile.length() else 0L

        return when {
            tempExists && tempLength > 0 ->
                scanPartialArtifact(
                    artifact = artifact,
                    tempFile = tempFile,
                    metaFile = metaFile,
                    tempLength = tempLength,
                )
            fileExists && file.length() == artifact.sizeInBytes -> {
                logger.debug(MODEL_FILE_SCANNER_TAG, "Model artifact $filename is valid (size matches)")
                ArtifactScanResult()
            }
            fileExists -> {
                logger.warning(
                    MODEL_FILE_SCANNER_TAG,
                    "Model artifact $filename has size mismatch! " +
                        "Expected: ${artifact.sizeInBytes}, Actual: ${file.length()}. Will re-download.",
                )
                ArtifactScanResult(invalid = true)
            }
            else ->
                scanMissingArtifact(
                    tempFile = tempFile,
                    metaFile = metaFile,
                    filename = filename,
                    tempExists = tempExists,
                )
        }
    }

    fun scanPartialArtifact(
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
            logger.debug(MODEL_FILE_SCANNER_TAG, "Model artifact $filename has valid partial download")
            ArtifactScanResult(partialBytes = resumeOffset)
        } else {
            logger.warning(MODEL_FILE_SCANNER_TAG, "Model artifact $filename has invalid/stale partial download. Deleting.")
            tempFile.delete()
            metaFile.delete()
            ArtifactScanResult(missing = true)
        }
    }

    fun scanMissingArtifact(
        tempFile: File,
        metaFile: File,
        filename: String,
        tempExists: Boolean,
    ): ArtifactScanResult {
        logger.debug(MODEL_FILE_SCANNER_TAG, "Model artifact $filename is missing")
        if (tempExists) {
            tempFile.delete()
        }
        if (metaFile.exists()) {
            metaFile.delete()
        }
        return ArtifactScanResult(missing = true)
    }

    fun removeOrphanedLegacyCollisionFiles(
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
            val legacyFile = delegate.getSafeFile(modelsDir, legacyFileName)
            if (!legacyFile.exists()) {
                return@forEach
            }
            logger.info(MODEL_FILE_SCANNER_TAG, "Removing orphaned legacy collision file: $legacyFileName")
            legacyFile.delete()
            delegate.getSafeFile(modelsDir, "${legacyFileName}${ModelConfig.TEMP_EXTENSION}").delete()
            delegate.getSafeFile(modelsDir, "${legacyFileName}${ModelConfig.TEMP_META_EXTENSION}").delete()
        }
    }
}
