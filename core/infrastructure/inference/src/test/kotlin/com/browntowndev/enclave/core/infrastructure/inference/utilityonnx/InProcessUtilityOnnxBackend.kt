package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class InProcessUtilityOnnxBackend(
    private val logTag: String,
) : UtilityOnnxExecutionBackend {
    private val executor = DirectUtilityOnnxExecutor()

    override suspend fun generate(request: UtilityOnnxGenerationRequest): String? =
        withContext(Dispatchers.IO) {
            val outcome = executor.execute(request)
            if (outcome.warning != null) {
                DebugLog.w(logTag, outcome.warning)
            }
            outcome.text
        }
}
