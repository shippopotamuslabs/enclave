package com.browntowndev.enclave.core.infrastructure.inference.media.local

import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationError
import com.browntowndev.enclave.localimagegen.NativeLocalImageGenRuntime
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class MnnCpuStableDiffusionBackend
    @Inject
    constructor(
        nativeRuntime: NativeLocalImageGenRuntime,
    ) : NativeStableDiffusionBackend(nativeRuntime, "MNN") {
        override val kind: LocalImageGenerationBackendKind = LocalImageGenerationBackendKind.CPU_MNN

        override fun checkRuntimePackaged(request: LocalImageGenerationNativeRequest) {
            val probe = nativeRuntime.probe(kind)
            if (probe < 1) {
                throw LocalImageGenerationError.RuntimeNotPackaged(
                    kind,
                    "MNN probe=$probe. Package the MNN runtime and models under ${request.modelDir}.",
                )
            }
        }
    }
