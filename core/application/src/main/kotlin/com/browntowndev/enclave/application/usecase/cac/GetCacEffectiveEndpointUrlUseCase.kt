package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacEffectiveEndpointPort
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads the effective CAC endpoint URL (ENC-1032): the ENC-1030 gateway,
 * or a debug-build daemon override. Chat uses this to decide whether the
 * session chooser can open, independent of any stored daemon URL.
 */
@Singleton
class GetCacEffectiveEndpointUrlUseCase
    @Inject
    constructor(
        private val effectiveEndpointPort: CacEffectiveEndpointPort,
    ) {
        suspend operator fun invoke(): String? = effectiveEndpointPort.effectiveEndpointUrlOrNull()
    }
