package com.browntowndev.enclave.core.infrastructure.data.toolarguments

import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import javax.inject.Inject

/**
 * [ToolArgumentsCodecPort] adapter delegating to [ToolArgumentsCodec], the
 * single owner of tool-argument wire shape (DTOs in this package).
 */
class ToolArgumentsCodecPortImpl
    @Inject
    constructor() : ToolArgumentsCodecPort {
        override fun encode(params: ToolParameters): String = ToolArgumentsCodec.encode(params)
    }
