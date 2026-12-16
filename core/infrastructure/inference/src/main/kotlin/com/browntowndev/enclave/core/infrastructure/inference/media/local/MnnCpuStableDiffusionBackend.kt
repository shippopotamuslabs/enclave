package com.browntowndev.enclave.core.infrastructure.inference.media.local

import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationError
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.localimagegen.NativeImageGenGenerateParams
import com.browntowndev.enclave.localimagegen.NativeLocalImageGenRuntime
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class MnnCpuStableDiffusionBackend
    @Inject
    constructor(
        private val nativeRuntime: NativeLocalImageGenRuntime,
    ) : LocalImageGenerationBackend {
        override val kind: LocalImageGenerationBackendKind = LocalImageGenerationBackendKind.CPU_MNN

        override fun cancel() {
            nativeRuntime.cancel()
        }

        override suspend fun generate(
            request: LocalImageGenerationNativeRequest,
        ): Result<LocalImageGenerationNativeResult> =
            suspendRunCatching {
                val probe = nativeRuntime.probe(kind)
                if (probe < 1) {
                    throw LocalImageGenerationError.RuntimeNotPackaged(
                        kind,
                        "MNN probe=$probe. Package the MNN runtime and models under ${request.modelDir}.",
                    )
                }
                val outputPath = "${request.outputPathPrefix}.png"
                val started = System.currentTimeMillis()
                val code =
                    nativeRuntime.generate(
                        NativeImageGenGenerateParams(
                            backend = kind,
                            modelDir = request.modelDir,
                            prompt = request.prompt,
                            negativePrompt = request.negativePrompt,
                            width = request.width,
                            height = request.height,
                            steps = request.steps,
                            cfgScale = request.cfgScale,
                            scheduler = request.scheduler,
                            seed = request.seed,
                            outputPath = outputPath,
                            mode = request.mode.toNative(),
                            denoiseStrength = request.denoiseStrength,
                            initImagePath = request.initImagePath,
                            memoryPolicy = request.memoryPolicy.toNative(),
                        ),
                    )
                if (code != 0) {
                    throwForNativeResultCode(code, "MNN", kind, request.modelId, nativeRuntime.lastGenerationError())
                }
                val file = File(outputPath)
                if (!file.exists()) {
                    throw LocalImageGenerationError.GenerationFailed(kind, "Output file missing after MNN run.")
                }
                LocalImageGenerationNativeResult(
                    outputPaths = listOf(file.absolutePath),
                    width = request.width,
                    height = request.height,
                    elapsedMillis = System.currentTimeMillis() - started,
                )
            }
    }
