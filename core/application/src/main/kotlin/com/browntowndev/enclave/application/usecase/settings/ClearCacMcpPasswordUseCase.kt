package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.security.CacCredentialPort
import javax.inject.Inject

open class ClearCacMcpPasswordUseCase
    @Inject
    constructor(
        private val cacCredentialPort: CacCredentialPort,
    ) {
        open suspend operator fun invoke() {
            cacCredentialPort.clearCacMcpPassword()
        }
    }
