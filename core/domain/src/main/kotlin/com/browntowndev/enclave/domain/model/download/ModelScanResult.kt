package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.artifactLocalFileNames

data class ModelScanResult(
    val missingModels: List<LocalModelAsset>,
    val partialDownloads: Map<String, Long>,
    val allValid: Boolean,
    val directoryError: Boolean = false,
    val invalidModels: List<LocalModelAsset> = emptyList(),
    val localZipInstallModels: List<LocalModelAsset> = emptyList(),
    /** Per-artifact names missing or invalid-size across scanned assets. */
    val missingOrInvalidFileNames: List<String> = emptyList(),
) {
    fun unresolvedAssets(expectedAssets: Iterable<LocalModelAsset>): List<LocalModelAsset> {
        val partialDownloadAssets =
            partialDownloads.keys.mapNotNull { filename ->
                expectedAssets.find { it.metadata.localFileName == filename }
            }
        return (missingModels + partialDownloadAssets + invalidModels + localZipInstallModels).distinct()
    }

    /**
     * Rebuilds this scan restricted to assets matching [keepAsset]: asset lists filtered,
     * partials kept only for [partialFileNames], and the missing/invalid names kept only when
     * in [allowedMissingOrInvalidFileNames] (defaulting to [partialFileNames]) plus the kept
     * partial keys, plus [extraMissingModels] file names appended.
     * [extraMissingModels] are appended to the missing list (carried-missing restoration),
     * distinct by lowercase SHA-256.
     */
    fun rescopedTo(
        keepAsset: (LocalModelAsset) -> Boolean,
        partialFileNames: Set<String>,
        allowedMissingOrInvalidFileNames: Set<String> = partialFileNames,
        extraMissingModels: List<LocalModelAsset> = emptyList(),
    ): ModelScanResult {
        val missing =
            (missingModels.filter(keepAsset) + extraMissingModels)
                .distinctBy { it.metadata.sha256.lowercase() }
        val invalid = invalidModels.filter(keepAsset)
        val localZips = localZipInstallModels.filter(keepAsset)
        val partials = partialDownloads.filterKeys { it in partialFileNames }
        val allowedFileNames = allowedMissingOrInvalidFileNames + partials.keys
        return ModelScanResult(
            missingModels = missing,
            partialDownloads = partials,
            allValid =
                computeAllValid(
                    directoryError = directoryError,
                    missingModels = missing,
                    invalidModels = invalid,
                    partialDownloads = partials,
                    localZipInstallModels = localZips,
                ),
            directoryError = directoryError,
            invalidModels = invalid,
            localZipInstallModels = localZips,
            missingOrInvalidFileNames =
                (missingOrInvalidFileNames.filter { it in allowedFileNames } +
                    extraMissingModels.artifactLocalFileNames())
                    .distinct(),
        )
    }

    companion object {
        /** Validity from [directoryError] plus the four scan collections; all must be clean. */
        fun computeAllValid(
            directoryError: Boolean,
            missingModels: Collection<LocalModelAsset>,
            invalidModels: Collection<LocalModelAsset>,
            partialDownloads: Map<String, Long>,
            localZipInstallModels: Collection<LocalModelAsset>,
        ): Boolean =
            !directoryError &&
                missingModels.isEmpty() &&
                invalidModels.isEmpty() &&
                partialDownloads.isEmpty() &&
                localZipInstallModels.isEmpty()
    }
}
