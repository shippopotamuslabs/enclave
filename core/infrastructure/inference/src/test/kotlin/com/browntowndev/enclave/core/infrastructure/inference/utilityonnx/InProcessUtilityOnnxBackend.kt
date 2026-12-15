package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class InProcessUtilityOnnxBackend(
    private val loggingPort: LoggingPort,
    private val logTag: String,
) : UtilityOnnxExecutionBackend {
    private val executor = DirectUtilityOnnxExecutor()

    override suspend fun generate(request: UtilityOnnxGenerationRequest): String? =
        withContext(Dispatchers.IO) {
            val outcome = executor.execute(request)
            if (outcome.warning != null) {
                loggingPort.warning(logTag, outcome.warning)
            }
            outcome.text
        }
}
