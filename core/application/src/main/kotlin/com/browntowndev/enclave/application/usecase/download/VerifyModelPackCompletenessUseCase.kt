package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackVerificationDepth
import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

class VerifyModelPackCompletenessUseCase
    @Inject
    constructor(
        private val modelPackVerifier: ModelPackVerifierPort,
        private val resolveModelCatalog: ResolveModelCatalogUseCase,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
    ) {
        suspend operator fun invoke(packId: String): Result<ModelPackCompleteness> {
            val catalog = resolveModelCatalog().getOrElse { return Result.failure(it) }
            val capabilities = capabilityPort.getCapabilities()
            val completeness =
                suspendRunCatching {
                    modelPackVerifier.verifyPackById(
                        catalog,
                        packId,
                        capabilities,
                        ModelPackVerificationDepth.SIZE_ON_DISK,
                    )
                }.getOrElse { return Result.failure(it) }
            return completeness?.let { Result.success(it) }
                ?: Result.failure(IllegalArgumentException("Unknown model pack: $packId"))
        }
    }
