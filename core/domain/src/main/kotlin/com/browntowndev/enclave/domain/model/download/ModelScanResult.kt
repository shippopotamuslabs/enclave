package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset

data class ModelScanResult(
    val missingModels: List<LocalModelAsset>,
    val partialDownloads: Map<String, Long>,
    val allValid: Boolean,
    val directoryError: Boolean = false,
    val invalidModels: List<LocalModelAsset> = emptyList(),
    val localZipInstallModels: List<LocalModelAsset> = emptyList(),
) {
    fun unresolvedAssets(expectedAssets: Iterable<LocalModelAsset>): List<LocalModelAsset> {
        val partialDownloadAssets =
            partialDownloads.keys.mapNotNull { filename ->
                expectedAssets.find { it.metadata.localFileName == filename }
            }
        return (missingModels + partialDownloadAssets + invalidModels + localZipInstallModels).distinct()
    }
}
