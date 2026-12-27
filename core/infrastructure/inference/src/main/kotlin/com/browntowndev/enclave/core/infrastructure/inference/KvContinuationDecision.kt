package com.browntowndev.enclave.core.infrastructure.inference

/** One continuation check: validity plus its prioritized failure reason, which never carries message content. */
internal data class KvContinuationDecision(
    val valid: Boolean,
    val failureWhy: String?,
)

internal fun decideKvContinuation(
    inputs: KvContinuationInputs,
    stored: StoredKvContinuation,
    prefixMismatchIndex: Int,
    continuationValid: Boolean,
): KvContinuationDecision {
    val failureWhy =
        when {
            !continuationValid -> "kv continuation flag is false"
            inputs.revision != stored.revision -> "transcript revision changed"
            inputs.systemPrompt != stored.systemPrompt -> "system prompt changed"
            inputs.sessionMessages.size <= stored.transcriptSize -> "follow-up transcript did not grow"
            prefixMismatchIndex >= 0 -> "prefix mismatch at $prefixMismatchIndex"
            else -> null
        }
    return KvContinuationDecision(valid = failureWhy == null, failureWhy = failureWhy)
}
