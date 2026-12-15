package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Inject

/**
 * Use case to determine which models need downloading based purely on the filesystem scan.
 *
 * If a file is missing, invalid (hash mismatch), or partially downloaded, it needs to be downloaded.
 * This removes the fragile database diffing logic that previously caused bugs with BYOK models.
 */
open class CheckModelEligibilityUseCase
    @Inject
    constructor() {
        /**
         * Determines which models need downloading based purely on the file scan.
         *
         * @param newModels The map of NEW model types to assets from remote config
         * @param scanResult Result of scanning the filesystem for existing model files
         * @return List of LocalModelAsset that need downloading (not already available)
         */
        open fun check(
            newModels: Map<ModelType, LocalModelAsset>,
            utilityAssets: List<LocalModelAsset> = emptyList(),
            scanResult: ModelScanResult,
        ): List<LocalModelAsset> = scanResult.unresolvedAssets(newModels.values + utilityAssets)
    }
