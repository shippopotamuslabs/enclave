package com.browntowndev.enclave

import com.browntowndev.enclave.application.usecase.inference.InstallToolEnvelopeParserUseCase
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ToolEnvelopeParserFacadeInstaller
    @Inject
    constructor(
        private val installToolEnvelopeParserUseCase: InstallToolEnvelopeParserUseCase,
    ) {
        fun install() {
            installToolEnvelopeParserUseCase.install()
        }
    }
