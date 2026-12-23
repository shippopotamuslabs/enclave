package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath

interface UtilityModelFilePort {
    suspend fun resolveUtilityModelPath(utilityType: UtilityType): DownloadedModelPath?

    /**
     * Resolves the absolute on-disk path of a downloaded local model file, or `null` when the
     * file is not present or fails its persisted size/checksum metadata.
     */
    suspend fun resolveLocalModelPath(metadata: LocalModelMetadata): DownloadedModelPath?
}
