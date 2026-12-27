package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelArtifact
import com.browntowndev.enclave.domain.model.config.LocalModelAsset

data class AssetScanOutcome(
    val missing: Boolean,
    val invalid: Boolean,
    val partialBytes: Map<String, Long> = emptyMap(),
    val localZipReady: Boolean = false,
    /** Per-artifact names whose scan was missing or invalid-size. */
    val missingOrInvalidArtifactFileNames: List<String> = emptyList(),
) {
    val isCompleteArtifact: Boolean
        get() = !missing && !invalid && partialBytes.isEmpty()
}

object ModelScanClassifier {
    fun isValidPartialDownload(
        metaExpectedSizeBytes: Long,
        metaExpectedSha256: String,
        artifact: LocalModelArtifact,
        resumeOffset: Long,
    ): Boolean =
        metaExpectedSizeBytes == artifact.sizeInBytes &&
            metaExpectedSha256 == artifact.sha256 &&
            resumeOffset in 1 until metaExpectedSizeBytes

    fun classifyQnnZipOutcome(
        artifactsPresent: Boolean,
        zipArtifactOutcome: AssetScanOutcome,
        zipArtifactLocalFileName: String,
        zipHashMatches: () -> Boolean,
    ): AssetScanOutcome =
        when {
            artifactsPresent -> AssetScanOutcome(missing = false, invalid = false)
            !zipArtifactOutcome.isCompleteArtifact -> zipArtifactOutcome
            zipHashMatches() -> AssetScanOutcome(missing = false, invalid = false, localZipReady = true)
            else ->
                AssetScanOutcome(
                    missing = false,
                    invalid = true,
                    missingOrInvalidArtifactFileNames =
                        (zipArtifactOutcome.missingOrInvalidArtifactFileNames + zipArtifactLocalFileName).distinct(),
                )
        }

    fun aggregate(outcomes: List<Pair<LocalModelAsset, AssetScanOutcome>>): ModelScanResult {
        val missingModels = mutableListOf<LocalModelAsset>()
        val partialDownloads = mutableMapOf<String, Long>()
        val invalidModels = mutableListOf<LocalModelAsset>()
        val localZipInstallModels = mutableListOf<LocalModelAsset>()
        val missingOrInvalidFileNames = mutableListOf<String>()

        for ((asset, outcome) in outcomes) {
            partialDownloads.putAll(outcome.partialBytes)
            missingOrInvalidFileNames.addAll(outcome.missingOrInvalidArtifactFileNames)
            when {
                outcome.invalid -> invalidModels.add(asset)
                outcome.localZipReady -> localZipInstallModels.add(asset)
                outcome.missing -> missingModels.add(asset)
            }
        }

        val distinctMissing = missingModels.distinct()
        val distinctInvalid = invalidModels.distinct()
        val distinctLocalZips = localZipInstallModels.distinct()
        return ModelScanResult(
            missingModels = distinctMissing,
            partialDownloads = partialDownloads,
            allValid =
                ModelScanResult.computeAllValid(
                    directoryError = false,
                    missingModels = distinctMissing,
                    invalidModels = distinctInvalid,
                    partialDownloads = partialDownloads,
                    localZipInstallModels = distinctLocalZips,
                ),
            invalidModels = distinctInvalid,
            localZipInstallModels = distinctLocalZips,
            missingOrInvalidFileNames = missingOrInvalidFileNames.distinct(),
        )
    }
}
