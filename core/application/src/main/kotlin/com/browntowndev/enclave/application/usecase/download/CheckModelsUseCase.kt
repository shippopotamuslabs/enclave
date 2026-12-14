package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import javax.inject.Inject

/**
 * Use case that performs pure filesystem scanning and eligibility checking.
 * Extracts the check logic from ModelDownloadOrchestratorImpl to provide a
 * clean separation of concerns for the domain layer.
 *
 * This use case:
 * - Scans the filesystem for model files
 * - Determines which models need downloading based on eligibility
 * - Returns the result without modifying any state
 * - Logs all results for debugging/auditing
 */
open class CheckModelsUseCase
    @Inject
    constructor(
        private val fileScanner: ModelFileScannerPort,
        private val checkModelEligibilityUseCase: CheckModelEligibilityUseCase,
    ) {
        /**
         * Performs filesystem scan and eligibility check for the given models.
         *
         * @param expectedModels The map of model types to assets expected from remote config (from cache)
         * @return DownloadModelsResult containing models that need downloading and scan result
         */
        open suspend operator fun invoke(
            expectedModels: Map<ModelType, LocalModelAsset>,
            utilityAssets: List<LocalModelAsset> = emptyList(),
        ): DownloadModelsResult {
            // Scan filesystem comparing what's expected vs what's physically on disk
            val scan =
                fileScanner.scanAndCreateDirIfNotExist(
                    expectedModels = expectedModels,
                    utilityAssets = utilityAssets,
                )

            // Handle directory creation error: the scan flag is the typed outcome;
            // callers branch on it instead of catching an exception.
            if (scan.directoryError) {
                return DownloadModelsResult(
                    allModels = expectedModels,
                    utilityAssets = utilityAssets,
                    modelsToDownload = emptyList(),
                    scanResult = scan,
                )
            }

            // Use CheckModelEligibilityUseCase to determine which models need downloading
            val missingAssets =
                checkModelEligibilityUseCase.check(
                    newModels = expectedModels,
                    utilityAssets = utilityAssets,
                    scanResult = scan,
                )

            // Return both the scan result and models that need downloading
            return DownloadModelsResult(
                allModels = expectedModels,
                utilityAssets = utilityAssets,
                modelsToDownload = missingAssets,
                scanResult = scan,
            )
        }
    }
