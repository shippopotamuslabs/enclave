package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

/**
 * Executes LFM2 utility-ONNX text generation (title generation or compaction summarization)
 * on behalf of [Lfm2UtilityOnnxRunner].
 */
fun interface UtilityOnnxExecutionBackend {
    suspend fun generate(request: UtilityOnnxGenerationRequest): String?
}
