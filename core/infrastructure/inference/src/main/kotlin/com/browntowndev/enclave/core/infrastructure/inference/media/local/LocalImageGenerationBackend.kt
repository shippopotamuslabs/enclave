package com.browntowndev.enclave.core.infrastructure.inference.media.local

import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationError
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationMemoryPolicy
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelPolicy
import com.browntowndev.enclave.domain.util.telemetry.CorrelationIdGenerator
import com.browntowndev.enclave.localimagegen.LocalImageGenConstants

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

/**
 * The single failure mapping for a nonzero native generation result, shared
 * by every backend (ENC-946). An init failure
 * ([LocalImageGenConstants.RESULT_INIT_FAILED]) becomes the typed
 * [LocalImageGenerationError.EngineUnavailable] carrying a fresh correlation
 * id; the backends only throw it, and the generator boundary records it as an
 * exceptional failure exactly once. Any other code stays a plain
 * [LocalImageGenerationError.GenerationFailed].
 */
internal fun throwForNativeResultCode(
    code: Int,
    backendLabel: String,
    backend: LocalImageGenerationBackendKind,
    modelId: LocalImageGenerationModelId,
    nativeDetail: String?,
): Nothing {
    if (code == LocalImageGenConstants.RESULT_INIT_FAILED) {
        throw LocalImageGenerationError.EngineUnavailable(
            backend = backend,
            modelId = modelId,
            detail = nativeDetail?.takeIf { it.isNotBlank() } ?: "no native detail reported",
            correlationId = CorrelationIdGenerator.generate(),
        )
    }
    val detail = nativeDetail?.let { ": $it" }.orEmpty()
    throw LocalImageGenerationError.GenerationFailed(
        backend,
        "Native $backendLabel returned code $code$detail",
    )
}

internal fun LocalImageGenerationMode.toNative(): Int =
    when (this) {
        LocalImageGenerationMode.TXT2IMG -> LocalImageGenConstants.MODE_TXT2IMG
        LocalImageGenerationMode.IMG2IMG -> LocalImageGenConstants.MODE_IMG2IMG
    }

internal fun LocalImageGenerationMemoryPolicy.toNative(): Int =
    when (this) {
        LocalImageGenerationMemoryPolicy.FULL -> LocalImageGenConstants.MEMORY_POLICY_FULL
        LocalImageGenerationMemoryPolicy.LOW_RAM -> LocalImageGenConstants.MEMORY_POLICY_LOW_RAM
    }
