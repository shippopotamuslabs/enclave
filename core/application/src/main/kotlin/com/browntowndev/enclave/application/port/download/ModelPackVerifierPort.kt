package com.browntowndev.enclave.application.port.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackVerificationDepth
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities

interface ModelPackVerifierPort {
    suspend fun verifyPack(
        pack: ModelPack,
        capabilities: LocalImageGenerationCapabilities,
        depth: ModelPackVerificationDepth = ModelPackVerificationDepth.SIZE_ON_DISK,
    ): ModelPackCompleteness

    suspend fun verifyPackById(
        catalog: ParsedModelCatalog,
        packId: String,
        capabilities: LocalImageGenerationCapabilities,
        depth: ModelPackVerificationDepth = ModelPackVerificationDepth.SIZE_ON_DISK,
    ): ModelPackCompleteness?

    /**
     * Dual-checks one standalone (non-pack) asset against files on disk: runnable
     * artifacts present -> INSTALLED, retained source zip only ->
     * ZIP_READY_TO_INSTALL, otherwise NEEDS_DOWNLOAD. Never catalog/registry state.
     */
    suspend fun verifyStandalonePresence(
        asset: LocalModelAsset,
        capabilities: LocalImageGenerationCapabilities,
        depth: ModelPackVerificationDepth = ModelPackVerificationDepth.SIZE_ON_DISK,
    ): PackPresenceState
}
