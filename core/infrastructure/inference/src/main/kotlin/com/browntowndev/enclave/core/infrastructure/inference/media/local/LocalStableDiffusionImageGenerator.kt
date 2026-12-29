package com.browntowndev.enclave.core.infrastructure.inference.media.local

import android.app.ActivityManager
import android.content.Context
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitFailureOutcomeSafely
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.resolvedImg2ImgDenoiseStrength
import com.browntowndev.enclave.domain.model.media.ImageGenerationTarget
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationError
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationMemoryPolicy
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelPolicy
import com.browntowndev.enclave.application.port.download.QnnModelDirectoryPort
import com.browntowndev.enclave.domain.model.media.NormalizedLocalImageGenerationRequest
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.InferenceType
import com.browntowndev.enclave.domain.util.suspendRunCatching
import dagger.hilt.android.qualifiers.ApplicationContext
import com.browntowndev.enclave.localimagegen.NativeLocalImageGenRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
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
    // ENC-943 (LongParameterList, 9 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val engine: LocalImageGenerationEngine,
        private val nativeRuntime: NativeLocalImageGenRuntime,
        private val inferenceLockManager: InferenceLockManager,
        private val studioRepository: StudioPort,
        private val loggingPort: LoggingPort,
        private val telemetry: Telemetry,
        private val qnnModelDirectoryPort: QnnModelDirectoryPort,
        private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) {
        open suspend fun generate(
            prompt: String,
            target: ImageGenerationTarget.LocalStableDiffusion,
            settings: ImageGenerationSettings,
            onProgress: (ImageGenerationProgress) -> Unit = {},
        ): Result<LocalStableDiffusionGenerationResult> {
            val result =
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
                        runLockedGeneration(
                            request =
                                LocalGenerationInputs(
                                    prompt = prompt,
                                    target = target,
                                    settings = settings,
                                    normalized = normalized,
                                ),
                            outputDir = outputDir,
                            outputPrefix = outputPrefix,
                            onProgress = onProgress,
                        )
                    } finally {
                        inferenceLockManager.releaseLock(InferenceType.ON_DEVICE)
                    }
                }
            val cause = result.exceptionOrNull() ?: return result
            return try {
                mapGenerationFailure(cause = cause, target = target)
            } catch (e: CancellationException) {
                throw e
            } catch (mapped: Throwable) {
                Result.failure(mapped)
            }
        }

        /** Prompt/target/settings/normalized inputs threaded through one local generation (ENC-936 grouping). */
        private data class LocalGenerationInputs(
            val prompt: String,
            val target: ImageGenerationTarget.LocalStableDiffusion,
            val settings: ImageGenerationSettings,
            val normalized: NormalizedLocalImageGenerationRequest,
        )

        private suspend fun runLockedGeneration(
            request: LocalGenerationInputs,
            outputDir: File,
            outputPrefix: String,
            onProgress: (ImageGenerationProgress) -> Unit,
        ): LocalStableDiffusionGenerationResult {
            onProgress(ImageGenerationProgress.LoadingModel)
            val started = System.currentTimeMillis()
            onProgress(
                ImageGenerationProgress.Generating(
                    step = 0,
                    totalSteps = request.normalized.diffusionSteps,
                ),
            )
            val referenceUri = request.settings.referenceImageUri
            val mode = resolveGenerationMode(referenceUri)
            requireImg2ImgCapability(mode = mode, target = request.target)
            var initImage: InitImagePreparation? = null
            try {
                initImage =
                    prepareInitImage(
                        referenceUri = referenceUri,
                        outputDir = outputDir,
                        target = request.target,
                    )
                val nativeRequest =
                    buildNativeLocalRequest(
                        request = request,
                        outputPrefix = outputPrefix,
                        mode = mode,
                        initImagePath = initImage.path,
                    )
                logNativeGenerationRequest(
                    prompt = request.prompt,
                    target = request.target,
                    nativeRequest = nativeRequest,
                )
                val output =
                    runEngineGeneration(
                        nativeRequest = nativeRequest,
                        started = started,
                        onProgress = onProgress,
                    )
                onProgress(ImageGenerationProgress.SavingOutput)
                return LocalStableDiffusionGenerationResult(
                    outputFileReferences = output.outputPaths,
                    width = output.width,
                    height = output.height,
                    elapsedMillis = output.elapsedMillis,
                    backend = request.target.selectedBackend,
                )
            } finally {
                initImage?.file?.delete()
            }
        }

        private data class InitImagePreparation(
            val path: String?,
            val file: File?,
        )

        private fun resolveGenerationMode(referenceUri: String?): LocalImageGenerationMode =
            if (referenceUri != null) {
                LocalImageGenerationMode.IMG2IMG
            } else {
                LocalImageGenerationMode.TXT2IMG
            }

        private fun requireImg2ImgCapability(
            mode: LocalImageGenerationMode,
            target: ImageGenerationTarget.LocalStableDiffusion,
        ) {
            val lacksCapability =
                mode == LocalImageGenerationMode.IMG2IMG &&
                    !qnnModelDirectoryPort.hasImg2ImgCapability(target.modelDir)
            if (lacksCapability) {
                throw LocalImageGenerationError.GenerationFailed(
                    target.selectedBackend,
                    "IMG2IMG_ENCODER_MISSING: model pack lacks vae_encoder.bin or vae_encoder.mnn",
                )
            }
        }

        private suspend fun prepareInitImage(
            referenceUri: String?,
            outputDir: File,
            target: ImageGenerationTarget.LocalStableDiffusion,
        ): InitImagePreparation {
            if (referenceUri == null) {
                return InitImagePreparation(path = null, file = null)
            }
            val bytes =
                studioRepository.readMediaBytes(referenceUri)
                    ?: throw LocalImageGenerationError.GenerationFailed(
                        target.selectedBackend,
                        "Reference image could not be read.",
                    )
            val initFile = File(outputDir, "init-${UUID.randomUUID()}.png")
            initFile.writeBytes(bytes)
            return InitImagePreparation(path = initFile.absolutePath, file = initFile)
        }

        private fun buildNativeLocalRequest(
            request: LocalGenerationInputs,
            outputPrefix: String,
            mode: LocalImageGenerationMode,
            initImagePath: String?,
        ): LocalImageGenerationNativeRequest {
            val memoryClass =
                (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
                    .memoryClass
            val memoryPolicy =
                LocalImageGenerationModelPolicy.memoryPolicyFor(request.target.modelId, memoryClass)
            return LocalImageGenerationNativeRequest(
                backend = request.target.selectedBackend,
                modelId = request.target.modelId,
                modelDir = request.target.modelDir.raw,
                prompt = request.prompt,
                // No user-supplied negative prompt exists in
                // the local path today; always send the
                // default so the Juggernaut-family priors
                // have their standard counterweight (ENC-946).
                negativePrompt = LocalImageGenerationModelPolicy.DEFAULT_NEGATIVE_PROMPT,
                width = request.normalized.width,
                height = request.normalized.height,
                steps = request.normalized.diffusionSteps,
                cfgScale = request.normalized.cfgScale,
                scheduler = request.normalized.scheduler,
                seed = request.settings.seed.toLongOrNull() ?: System.nanoTime(),
                outputPathPrefix = outputPrefix,
                mode = mode,
                initImagePath = initImagePath,
                denoiseStrength =
                    LocalImageGenerationModelPolicy.resolveImg2ImgDenoiseStrength(
                        request.target.modelId,
                        request.settings,
                    ),
                memoryPolicy = memoryPolicy,
            )
        }

        private fun logNativeGenerationRequest(
            prompt: String,
            target: ImageGenerationTarget.LocalStableDiffusion,
            nativeRequest: LocalImageGenerationNativeRequest,
        ) {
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
        }

        private suspend fun runEngineGeneration(
            nativeRequest: LocalImageGenerationNativeRequest,
            started: Long,
            onProgress: (ImageGenerationProgress) -> Unit,
        ): LocalImageGenerationNativeResult =
            withContext(dispatcher) {
                val progressJob =
                    coroutineContext[Job]?.let { parentJob ->
                        kotlinx.coroutines.CoroutineScope(coroutineContext).launch {
                            pollNativeGenerationProgress(onProgress)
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

        private suspend fun CoroutineScope.pollNativeGenerationProgress(
            onProgress: (ImageGenerationProgress) -> Unit,
        ) {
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
        }

        private suspend fun mapGenerationFailure(
            cause: Throwable,
            target: ImageGenerationTarget.LocalStableDiffusion,
        ): Nothing =
            when (cause) {
                is kotlinx.coroutines.CancellationException,
                is InferenceBusyException,
                is IllegalArgumentException,
                -> throw cause
                is LocalImageGenerationError -> {
                    // The generator is the boundary that surfaces local
                    // generation failures, so an engine-init failure logs
                    // locally and emits a bounded outcome once here (ENC-946, ENC-1288).
                    if (cause is LocalImageGenerationError.EngineUnavailable) {
                        loggingPort.error(
                            TAG,
                            "Local image engine failed to initialize for model ${cause.modelId} on " +
                                "${cause.backend} (Ref: ${cause.correlationId}): ${cause.detail}",
                            cause,
                        )
                        telemetry.emitFailureOutcomeSafely(
                            operationName = ENGINE_INIT_OPERATION,
                            errorType = OperationErrorType.UNEXPECTED_FAILURE,
                            isTerminal = true,
                            timestampMs = System.currentTimeMillis(),
                            correlationId = cause.correlationId.takeIf { it.isNotBlank() }?.let(::CorrelationId),
                            onFailure = { emitFailure ->
                                loggingPort.warning(
                                    TAG,
                                    "Failed to emit local image engine init outcome: ${emitFailure::class.simpleName}",
                                )
                            },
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

        private companion object {
            const val TAG = "LocalImageGeneration"
            const val ENGINE_INIT_OPERATION = "image.local.engine_init"
            const val OUTPUT_SUBDIR = "local-image-gen"
            const val GENERATION_FAILED = "Local image generation failed."
            const val PROGRESS_POLL_INTERVAL_MS = 500L
            val SLOW_GENERATION_WARNING_MS = 3.minutes.inWholeMilliseconds
        }
    }
