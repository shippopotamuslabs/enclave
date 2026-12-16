package com.browntowndev.enclave.core.infrastructure.inference.media.local

import android.app.ActivityManager
import android.content.Context
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.resolvedImg2ImgDenoiseStrength
import com.browntowndev.enclave.domain.model.media.ImageGenerationTarget
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationError
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationMemoryPolicy
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelPolicy
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationPaths
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.InferenceType
import com.browntowndev.enclave.domain.util.suspendRunCatching
import dagger.hilt.android.qualifiers.ApplicationContext
import com.browntowndev.enclave.localimagegen.NativeLocalImageGenRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes

data class LocalStableDiffusionGenerationResult(
    val outputFileReferences: List<String>,
    val width: Int,
    val height: Int,
    val elapsedMillis: Long? = null,
    val backend: com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind,
)

/**
 * Runs on-device diffusion via [LocalImageGenerationEngine] (QNN NPU, MNN CPU).
 * Vulkan / stable-diffusion.cpp is not used.
 */
open class LocalStableDiffusionImageGenerator
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val engine: LocalImageGenerationEngine,
        private val nativeRuntime: NativeLocalImageGenRuntime,
        private val inferenceLockManager: InferenceLockManager,
        private val studioRepository: StudioPort,
        private val loggingPort: LoggingPort,
        private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) {
        open suspend fun generate(
            prompt: String,
            target: ImageGenerationTarget.LocalStableDiffusion,
            settings: ImageGenerationSettings,
            onProgress: (ImageGenerationProgress) -> Unit = {},
        ): Result<LocalStableDiffusionGenerationResult> =
            suspendRunCatching {
                onProgress(ImageGenerationProgress.PreparingModel)
                val normalized =
                    LocalImageGenerationModelPolicy.normalizeRequest(
                        modelId = target.modelId,
                        settings = settings,
                    )
                val outputDir = File(context.cacheDir, OUTPUT_SUBDIR).apply { mkdirs() }
                val outputPrefix = File(outputDir, "local-${UUID.randomUUID()}").absolutePath

                if (!inferenceLockManager.acquireLock(InferenceType.ON_DEVICE)) {
                    throw LocalImageGenerationError.Busy()
                }
                try {
                    onProgress(ImageGenerationProgress.LoadingModel)
                    val started = System.currentTimeMillis()
                    onProgress(
                        ImageGenerationProgress.Generating(
                            step = 0,
                            totalSteps = normalized.diffusionSteps,
                        ),
                    )
                    val referenceUri = settings.referenceImageUri
                    val mode =
                        if (referenceUri != null) {
                            LocalImageGenerationMode.IMG2IMG
                        } else {
                            LocalImageGenerationMode.TXT2IMG
                        }
                    if (mode == LocalImageGenerationMode.IMG2IMG &&
                        !LocalImageGenerationPaths.hasImg2ImgCapability(java.io.File(target.modelDir))
                    ) {
                        throw LocalImageGenerationError.GenerationFailed(
                            target.selectedBackend,
                            "IMG2IMG_ENCODER_MISSING: model pack lacks vae_encoder.bin or vae_encoder.mnn",
                        )
                    }
                    var initImageFile: File? = null
                    try {
                        val initImagePath =
                            referenceUri?.let { uri ->
                                val bytes =
                                    studioRepository.readMediaBytes(uri)
                                        ?: throw LocalImageGenerationError.GenerationFailed(
                                            target.selectedBackend,
                                            "Reference image could not be read.",
                                        )
                                val initFile = File(outputDir, "init-${UUID.randomUUID()}.png")
                                initFile.writeBytes(bytes)
                                initImageFile = initFile
                                initFile.absolutePath
                            }
                        val memoryClass =
                            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
                                .memoryClass
                        val memoryPolicy =
                            LocalImageGenerationModelPolicy.memoryPolicyFor(target.modelId, memoryClass)
                        val nativeRequest =
                            LocalImageGenerationNativeRequest(
                                backend = target.selectedBackend,
                                modelId = target.modelId,
                                modelDir = target.modelDir,
                                prompt = prompt,
                                // No user-supplied negative prompt exists in
                                // the local path today; always send the
                                // default so the Juggernaut-family priors
                                // have their standard counterweight (ENC-946).
                                negativePrompt = LocalImageGenerationModelPolicy.DEFAULT_NEGATIVE_PROMPT,
                                width = normalized.width,
                                height = normalized.height,
                                steps = normalized.diffusionSteps,
                                cfgScale = normalized.cfgScale,
                                scheduler = normalized.scheduler,
                                seed = settings.seed.toLongOrNull() ?: System.nanoTime(),
                                outputPathPrefix = outputPrefix,
                                mode = mode,
                                initImagePath = initImagePath,
                                denoiseStrength =
                                    LocalImageGenerationModelPolicy.resolveImg2ImgDenoiseStrength(
                                        target.modelId,
                                        settings,
                                    ),
                                memoryPolicy = memoryPolicy,
                            )
                        // Diagnosability for conditioning failures (ENC-946):
                        // the effective negative prompt and CFG are app-side
                        // values and safe to log; the user's prompt text is
                        // not logged in a zero-knowledge app, only its length.
                        loggingPort.info(
                            TAG,
                            "Local generation request: model=${target.modelId} backend=${target.selectedBackend} " +
                                "promptLength=${prompt.length} negative=\"${nativeRequest.negativePrompt}\" " +
                                "cfg=${nativeRequest.cfgScale} steps=${nativeRequest.steps} " +
                                "size=${nativeRequest.width}x${nativeRequest.height} scheduler=${nativeRequest.scheduler}",
                        )
                        val output =
                            withContext(dispatcher) {
                                val progressJob =
                                    coroutineContext[Job]?.let { parentJob ->
                                        kotlinx.coroutines.CoroutineScope(coroutineContext).launch {
                                            var lastReportedStep = -1
                                            while (isActive) {
                                                ensureActive()
                                                nativeRuntime.currentGenerationProgress()?.let { (step, total) ->
                                                    if (step != lastReportedStep) {
                                                        lastReportedStep = step
                                                        onProgress(
                                                            ImageGenerationProgress.Generating(
                                                                step = step,
                                                                totalSteps = total,
                                                            ),
                                                        )
                                                    }
                                                }
                                                delay(PROGRESS_POLL_INTERVAL_MS)
                                            }
                                        }.also { job ->
                                            parentJob.invokeOnCompletion { cause ->
                                                if (cause is CancellationException) {
                                                    engine.cancel()
                                                }
                                                job.cancel()
                                            }
                                        }
                                    }
                                try {
                                    val result = engine.generate(nativeRequest).getOrThrow()
                                    val elapsed = System.currentTimeMillis() - started
                                    if (elapsed > SLOW_GENERATION_WARNING_MS) {
                                        loggingPort.warning(
                                            TAG,
                                            "Local generation exceeded ${SLOW_GENERATION_WARNING_MS}ms (elapsed=$elapsed)",
                                        )
                                    }
                                    result
                                } finally {
                                    progressJob?.cancel()
                                }
                            }
                        onProgress(ImageGenerationProgress.SavingOutput)
                        LocalStableDiffusionGenerationResult(
                            outputFileReferences = output.outputPaths,
                            width = output.width,
                            height = output.height,
                            elapsedMillis = output.elapsedMillis,
                            backend = target.selectedBackend,
                        )
                    } finally {
                        initImageFile?.delete()
                    }
                } finally {
                    inferenceLockManager.releaseLock(InferenceType.ON_DEVICE)
                }
            }.recoverCatching { cause ->
                when (cause) {
                    is kotlinx.coroutines.CancellationException,
                    is InferenceBusyException,
                    is IllegalArgumentException,
                    -> throw cause
                    is LocalImageGenerationError -> {
                        // The generator is the boundary that surfaces local
                        // generation failures, so an engine-init failure is
                        // recorded here, exactly once (ENC-946); the backend
                        // that created the error only threw it.
                        if (cause is LocalImageGenerationError.EngineUnavailable) {
                            loggingPort.recordExceptionalFailure(
                                TAG,
                                "Local image engine failed to initialize for model ${cause.modelId} on " +
                                    "${cause.backend} (Ref: ${cause.correlationId}): ${cause.detail}",
                                cause,
                            )
                        }
                        throw cause
                    }
                    else -> throw LocalImageGenerationError.GenerationFailed(
                        target.selectedBackend,
                        GENERATION_FAILED,
                        cause,
                    )
                }
            }

        private companion object {
            const val TAG = "LocalImageGeneration"
            const val OUTPUT_SUBDIR = "local-image-gen"
            const val GENERATION_FAILED = "Local image generation failed."
            const val PROGRESS_POLL_INTERVAL_MS = 500L
            val SLOW_GENERATION_WARNING_MS = 3.minutes.inWholeMilliseconds
        }
    }
