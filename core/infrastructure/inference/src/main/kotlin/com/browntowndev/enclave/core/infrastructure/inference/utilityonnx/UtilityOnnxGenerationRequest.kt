package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

/**
 * Parameters for executing a single utility-ONNX generation request (title generation
 * or compaction summarization) across the process boundary (ENC-870).
 */
data class UtilityOnnxGenerationRequest(
    val graphPath: String,
    val tokenizerPath: String,
    val configJson: String,
    val userMessage: String,
    val timeoutMs: Long,
)
