package com.browntowndev.enclave.domain.model.media

sealed class LocalImageGenerationError(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    class UnsupportedDevice(
        reasons: List<String>,
    ) : LocalImageGenerationError(
            "This device does not support on-device image generation. ${reasons.joinToString("; ")}",
        )

    class RuntimeNotPackaged(
        backend: LocalImageGenerationBackendKind,
        detail: String,
    ) : LocalImageGenerationError(
            "${backend.name} runtime not available: $detail",
        )

    class ModelNotReady(
        modelId: LocalImageGenerationModelId,
        state: LocalImageGenerationInstallState,
    ) : LocalImageGenerationError(
            "Model $modelId is not ready (state=$state).",
        )

    class GenerationFailed(
        backend: LocalImageGenerationBackendKind,
        detail: String,
        cause: Throwable? = null,
    ) : LocalImageGenerationError(
            "Local image generation failed on ${backend.name}: $detail",
            cause,
        )

    /**
     * The diffusion engine could not initialize for this model (ENC-946): a
     * component it needs (tokenizer, CLIP, UNet, VAE) failed to load. This is
     * an app defect, not a user or model-content problem, so the message is
     * the honest user copy plus the support [correlationId]; the native
     * [detail] rides along for logs and tests, never for the user. The
     * backend that creates this error only throws it; the generator boundary
     * that surfaces it records it as an exceptional failure under the same
     * [correlationId], exactly once.
     */
    class EngineUnavailable(
        val backend: LocalImageGenerationBackendKind,
        val modelId: LocalImageGenerationModelId,
        val detail: String,
        val correlationId: String,
    ) : LocalImageGenerationError(
            "There's a problem with the app, so it can't use this model right now. (Ref: $correlationId)",
        )

    class Cancelled : LocalImageGenerationError("Image generation cancelled.")

    class Busy : LocalImageGenerationError("Another on-device inference task is running.")
}
