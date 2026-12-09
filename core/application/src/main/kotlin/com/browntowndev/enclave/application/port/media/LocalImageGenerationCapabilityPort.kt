package com.browntowndev.enclave.application.port.media

import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities

interface LocalImageGenerationCapabilityPort {
    fun getCapabilities(): LocalImageGenerationCapabilities
}
