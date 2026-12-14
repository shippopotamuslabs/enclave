package com.browntowndev.enclave.domain.model.error

/**
 * Thrown when an inference slot cannot be resolved to a configured model:
 * no default assignment, no local/API configuration, or no local asset
 * (ENC-790). Callers that must degrade gracefully (optional compaction
 * summarization, council pipelines) catch this type specifically instead
 * of broad [Exception]. Subtypes [IllegalStateException] so existing
 * transport-level failure mapping is unchanged.
 */
class InferenceModelNotConfiguredException(
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)
