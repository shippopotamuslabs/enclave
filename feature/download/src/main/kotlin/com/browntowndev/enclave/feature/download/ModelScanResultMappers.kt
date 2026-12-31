package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.domain.model.download.ModelScanResult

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
