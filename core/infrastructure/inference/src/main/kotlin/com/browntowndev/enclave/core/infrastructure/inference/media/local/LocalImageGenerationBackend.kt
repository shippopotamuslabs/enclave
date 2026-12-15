package com.browntowndev.enclave.core.infrastructure.inference.media.local

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationError
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationMemoryPolicy
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelPolicy
import com.browntowndev.enclave.domain.util.telemetry.CorrelationIdGenerator

enum class LocalImageGenerationMode {
    TXT2IMG,
    IMG2IMG,
}

data class LocalImageGenerationNativeRequest(
    val backend: LocalImageGenerationBackendKind,
    val modelId: LocalImageGenerationModelId,
    val modelDir: String,
    val prompt: String,
    val negativePrompt: String?,
    val width: Int,
    val height: Int,
    val steps: Int,
    val cfgScale: Float,
    val scheduler: String,
    val seed: Long,
    val outputPathPrefix: String,
    val mode: LocalImageGenerationMode = LocalImageGenerationMode.TXT2IMG,
    val initImagePath: String? = null,
    val denoiseStrength: Float = LocalImageGenerationModelPolicy.DEFAULT_IMG2IMG_DENOISE_STRENGTH,
    val memoryPolicy: LocalImageGenerationMemoryPolicy = LocalImageGenerationMemoryPolicy.LOW_RAM,
)

data class LocalImageGenerationNativeResult(
    val outputPaths: List<String>,
    val width: Int,
    val height: Int,
    val elapsedMillis: Long,
)

interface LocalImageGenerationBackend {
    val kind: LocalImageGenerationBackendKind

    fun cancel() {}

    suspend fun generate(request: LocalImageGenerationNativeRequest): Result<LocalImageGenerationNativeResult>
}

private const val ENGINE_UNAVAILABLE_TAG = "LocalImageGeneration"

/**
 * Builds the typed failure for a native engine-init failure (ENC-946) and
 * records it as an exceptional failure under a fresh correlation id. This is
 * the single recording site for this failure class: the backends create the
 * error here, and every layer above only propagates it, so the exceptional
 * record fires exactly once and carries the same correlation id the user
 * sees in the error copy.
 */
internal fun recordEngineUnavailable(
    loggingPort: LoggingPort,
    backend: LocalImageGenerationBackendKind,
    modelId: LocalImageGenerationModelId,
    detail: String?,
): LocalImageGenerationError.EngineUnavailable {
    val correlationId = CorrelationIdGenerator.generate()
    val error =
        LocalImageGenerationError.EngineUnavailable(
            backend = backend,
            modelId = modelId,
            detail = detail?.takeIf { it.isNotBlank() } ?: "no native detail reported",
            correlationId = correlationId,
        )
    loggingPort.recordExceptionalFailure(
        ENGINE_UNAVAILABLE_TAG,
        "Local image engine failed to initialize for model $modelId on $backend " +
            "(Ref: $correlationId): ${error.detail}",
        error,
    )
    return error
}
