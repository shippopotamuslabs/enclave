package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

internal sealed interface UtilityOnnxRemoteResult {
    data class Completed(
        val text: String?,
        val warning: String?,
    ) : UtilityOnnxRemoteResult

    data class ProcessDied(
        val reason: String,
    ) : UtilityOnnxRemoteResult

    data class TransportFailed(
        val reason: String,
        val cause: Throwable? = null,
    ) : UtilityOnnxRemoteResult
}

internal fun interface UtilityOnnxProcessClient {
    suspend fun execute(request: UtilityOnnxGenerationRequest): UtilityOnnxRemoteResult
}
