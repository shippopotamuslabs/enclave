package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

/**
 * Executes LFM2 utility-ONNX text generation (title generation or compaction summarization)
 * on behalf of [Lfm2UtilityOnnxRunner].
 *
 * Contract: callers pass [UtilityOnnxGenerationRequest.userMessage] already truncated to
 * `max_input_chars`, and implementations return the raw decoded text without trimming or
 * blank-filtering (single-layer normalization is owned by [Lfm2UtilityOnnxRunner]).
 */
fun interface UtilityOnnxExecutionBackend {
    suspend fun generate(request: UtilityOnnxGenerationRequest): String?
}
