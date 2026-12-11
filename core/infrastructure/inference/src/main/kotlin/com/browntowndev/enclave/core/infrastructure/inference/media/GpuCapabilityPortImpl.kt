package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.application.port.media.GpuCapabilityPort
import com.browntowndev.enclave.application.port.media.LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import javax.inject.Inject

class GpuCapabilityPortImpl
    @Inject
    constructor(
        private val capabilityPort: LocalImageGenerationCapabilityPort,
    ) : GpuCapabilityPort {
        override fun isLocalImageGenerationSupported(): Boolean {
            if (!LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED) {
                return false
            }
            return capabilityPort.getCapabilities().isAnyBackendUsable
        }
    }
