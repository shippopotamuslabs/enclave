package com.browntowndev.enclave.core.infrastructure.inference.media.local

import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationError
import com.browntowndev.enclave.domain.model.media.QnnRuntimeLibraryCatalog
import com.browntowndev.enclave.localimagegen.NativeLocalImageGenRuntime
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class QnnStableDiffusionBackend
    @Inject
    constructor(
        nativeRuntime: NativeLocalImageGenRuntime,
    ) : NativeStableDiffusionBackend(nativeRuntime, "QNN") {
        override val kind: LocalImageGenerationBackendKind = LocalImageGenerationBackendKind.QNN_NPU

        override fun checkRuntimePackaged(request: LocalImageGenerationNativeRequest) {
            nativeRuntime.ensureQnnRuntimeForModel(request.modelId)
            val probe = nativeRuntime.probe(kind)
            if (probe < 2) {
                throw LocalImageGenerationError.RuntimeNotPackaged(
                    kind,
                    "QNN probe=$probe. Package libQnnHtp.so and model under ${request.modelDir}.",
                )
            }
            val skelName = QnnRuntimeLibraryCatalog.primarySkelLibraryFor(request.modelId)
            if (!nativeRuntime.isQnnRuntimeReadyForModel(request.modelId)) {
                throw LocalImageGenerationError.RuntimeNotPackaged(
                    kind,
                    "Missing QNN runtime $skelName for ${request.modelId}. " +
                        "Re-sync QNN assets (scripts/sync-qnn-jniLibs.sh) and reinstall the app.",
                )
            }
        }
    }
