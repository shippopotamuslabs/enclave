package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackVerificationDepth
import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

class VerifyModelPackCompletenessUseCase
    @Inject
    constructor(
        private val modelPackVerifier: ModelPackVerifierPort,
        private val resolveModelCatalog: ResolveModelCatalogUseCase,
    ) {
        suspend operator fun invoke(packId: String): Result<ModelPackCompleteness> =
            suspendRunCatching {
                val catalog = resolveModelCatalog().getOrThrow()
                modelPackVerifier.verifyPackById(
                    catalog,
                    packId,
                    ModelPackVerificationDepth.SIZE_ON_DISK,
                )
                    ?: throw IllegalArgumentException("Unknown model pack: $packId")
            }
    }
