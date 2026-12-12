package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.util.ToolEnvelopeParser
import javax.inject.Inject

/** Installs the tool-envelope parser port into the facade (ENC-651). */
open class InstallToolEnvelopeParserUseCase
    @Inject
    constructor(
        private val toolEnvelopeParserPort: ToolEnvelopeParserPort,
    ) {
        open fun install() {
            ToolEnvelopeParser.installPort(toolEnvelopeParserPort)
        }
    }
