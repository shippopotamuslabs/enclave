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
        ): List<LocalModelAsset> {
            val expectedAssets = newModels.values + utilityAssets

            // Also include partial downloads (incomplete .tmp files from failed downloads)
            val partialDownloadAssets =
                scanResult.partialDownloads.keys.mapNotNull { filename ->
                    expectedAssets.find { it.metadata.localFileName == filename }
                }

            // Check for invalid models from scan (MD5 mismatches)
            val invalidAssets = scanResult.invalidModels

            // Missing models from scan (plus QNN zips present locally waiting for extraction)
            val missingAssets = scanResult.missingModels

            // Combine missing, partial, invalid, and local-zip-ready models
            val allMissingAssets =
                missingAssets + partialDownloadAssets + invalidAssets + scanResult.localZipInstallModels

            // Preserve slot-specific assets even when they share the same file. The worker will
            // deduplicate the physical download by SHA256, but activation must keep every role.
            return allMissingAssets.distinct()
        }
    }
