package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelArtifact
import com.browntowndev.enclave.domain.model.config.LocalModelAsset

data class AssetScanOutcome(
    val missing: Boolean,
    val invalid: Boolean,
    val partialBytes: Map<String, Long> = emptyMap(),
    val localZipReady: Boolean = false,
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
        zipHashMatches: () -> Boolean,
    ): AssetScanOutcome =
        when {
            artifactsPresent -> AssetScanOutcome(missing = false, invalid = false)
            !zipArtifactOutcome.isCompleteArtifact -> zipArtifactOutcome
            zipHashMatches() -> AssetScanOutcome(missing = false, invalid = false, localZipReady = true)
            else -> AssetScanOutcome(missing = false, invalid = true)
        }

    fun aggregate(outcomes: List<Pair<LocalModelAsset, AssetScanOutcome>>): ModelScanResult {
        val missingModels = mutableListOf<LocalModelAsset>()
        val partialDownloads = mutableMapOf<String, Long>()
        val invalidModels = mutableListOf<LocalModelAsset>()
        val localZipInstallModels = mutableListOf<LocalModelAsset>()

        for ((asset, outcome) in outcomes) {
            partialDownloads.putAll(outcome.partialBytes)
            when {
                outcome.invalid -> invalidModels.add(asset)
                outcome.localZipReady -> localZipInstallModels.add(asset)
                outcome.missing -> missingModels.add(asset)
            }
        }

        return ModelScanResult(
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
}
