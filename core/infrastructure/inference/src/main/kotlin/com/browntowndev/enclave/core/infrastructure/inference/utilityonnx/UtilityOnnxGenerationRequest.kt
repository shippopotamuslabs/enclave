package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

/**
 * Parameters for executing a single utility-ONNX generation request (title generation
 * or compaction summarization) across the process boundary (ENC-870).
 *
 * [userMessage] must already be truncated by the caller ([Lfm2UtilityOnnxRunner]) to
 * `config.maxInputChars`; downstream executors (`DirectUtilityOnnxExecutor`,
 * `runTitleGeneration`) do not re-truncate input or trim decoded output.
 */
data class UtilityOnnxGenerationRequest(
    val graphPath: String,
    val tokenizerPath: String,
    val configJson: String,
    val userMessage: String,
    val timeoutMs: Long,
)
