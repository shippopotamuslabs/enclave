package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType

internal fun ModelScanResult.toUi(): ModelScanResultUi =
    ModelScanResultUi(
        missingModels = missingModels.map { it.toUi() },
        partialDownloads = partialDownloads,
        allValid = allValid,
        directoryError = directoryError,
        invalidModels = invalidModels.map { it.toUi() },
        localZipInstallModels = localZipInstallModels.map { it.toUi() },
        missingOrInvalidFileNames = missingOrInvalidFileNames,
    )

internal fun ModelScanResultUi.toDomain(): ModelScanResult =
    ModelScanResult(
        missingModels = missingModels.mapNotNull { it.toDomainOrNull() },
        partialDownloads = partialDownloads,
        allValid = allValid,
        directoryError = directoryError,
        invalidModels = invalidModels.mapNotNull { it.toDomainOrNull() },
        localZipInstallModels = localZipInstallModels.mapNotNull { it.toDomainOrNull() },
        missingOrInvalidFileNames = missingOrInvalidFileNames,
    )

internal fun LocalModelAsset.toUi(): DownloadLocalModelAssetUi =
    DownloadLocalModelAssetUi(
        metadata = metadata.toUi(),
        configurations = configurations.map { it.toUi() },
    )

/**
 * Drops assets whose non-null utilityType no longer resolves (retired types),
 * instead of reclassifying a utility asset as a non-utility slot model.
 */
internal fun DownloadLocalModelAssetUi.toDomainOrNull(): LocalModelAsset? {
    if (metadata.utilityType != null && UtilityType.fromApiValue(metadata.utilityType) == null) {
        return null
    }
    return LocalModelAsset(
        metadata = metadata.toDomain(),
        configurations = configurations.map { it.toDomain() },
    )
}

private fun LocalModelMetadata.toUi(): DownloadLocalModelMetadataUi =
    DownloadLocalModelMetadataUi(
        id = id.value,
        displayName = displayName,
        huggingFaceModelName = huggingFaceModelName,
        huggingFacePath = huggingFacePath,
        remoteFileName = remoteFileName,
        localFileName = localFileName,
        sha256 = sha256,
        sizeInBytes = sizeInBytes,
        modelFileFormat = modelFileFormat.name,
        source = source.name,
        utilityType = utilityType?.name,
        isMultimodal = isMultimodal,
        mmprojRemoteFileName = mmprojRemoteFileName,
        mmprojLocalFileName = mmprojLocalFileName,
        mmprojSha256 = mmprojSha256,
        mmprojSizeInBytes = mmprojSizeInBytes,
        requirement = requirement.name,
    )

private fun DownloadLocalModelMetadataUi.toDomain(): LocalModelMetadata =
    LocalModelMetadata(
        id = LocalModelId(id),
        displayName = displayName,
        huggingFaceModelName = huggingFaceModelName,
        huggingFacePath = huggingFacePath,
        remoteFileName = remoteFileName,
        localFileName = localFileName,
        sha256 = sha256,
        sizeInBytes = sizeInBytes,
        modelFileFormat = ModelFileFormat.valueOf(modelFileFormat),
        source = DownloadSource.valueOf(source),
        // Canonical lenient UtilityType parser (name or apiValue); retired
        // names resolve to null here, and toDomainOrNull drops those assets.
        utilityType = UtilityType.fromApiValue(utilityType),
        isMultimodal = isMultimodal,
        mmprojRemoteFileName = mmprojRemoteFileName,
        mmprojLocalFileName = mmprojLocalFileName,
        mmprojSha256 = mmprojSha256,
        mmprojSizeInBytes = mmprojSizeInBytes,
        requirement = CatalogAssetRequirement.valueOf(requirement),
    )

private fun LocalModelConfiguration.toUi(): DownloadLocalModelConfigurationUi =
    DownloadLocalModelConfigurationUi(
        id = id.value,
        localModelId = localModelId.value,
        displayName = displayName,
        maxTokens = maxTokens,
        contextWindow = contextWindow,
        temperature = temperature,
        topP = topP,
        topK = topK,
        minP = minP,
        repetitionPenalty = repetitionPenalty,
        thinkingEnabled = thinkingEnabled,
        reasoningBudget = reasoningBudget,
        systemPrompt = systemPrompt,
        isSystemPreset = isSystemPreset,
        defaultAssignments = defaultAssignments.map { it.name },
    )

private fun DownloadLocalModelConfigurationUi.toDomain(): LocalModelConfiguration =
    LocalModelConfiguration(
        id = LocalModelConfigurationId(id),
        localModelId = LocalModelId(localModelId),
        displayName = displayName,
        maxTokens = maxTokens,
        contextWindow = contextWindow,
        temperature = temperature,
        topP = topP,
        topK = topK,
        minP = minP,
        repetitionPenalty = repetitionPenalty,
        thinkingEnabled = thinkingEnabled,
        reasoningBudget = reasoningBudget,
        systemPrompt = systemPrompt,
        isSystemPreset = isSystemPreset,
        defaultAssignments = defaultAssignments.map { ModelType.valueOf(it) },
    )
