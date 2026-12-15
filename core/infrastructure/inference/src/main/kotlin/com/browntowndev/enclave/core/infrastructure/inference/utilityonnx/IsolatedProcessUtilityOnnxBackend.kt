package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.content.Context
import com.browntowndev.enclave.core.logging.LoggingPort
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs utility-ONNX inference in [UtilityOnnxProcessService] (`:utility_onnx`) via Binder IPC.
 *
 * If the remote worker process dies due to a native abort or crash, the main process receives
 * [UtilityOnnxRemoteResult.ProcessDied], logs a warning, and trips a session-scoped circuit breaker
 * so utility ONNX stays disabled for the remainder of the app session without affecting chat.
 */
@Singleton
class IsolatedProcessUtilityOnnxBackend
    internal constructor(
        private val loggingPort: LoggingPort,
        private val processClient: UtilityOnnxProcessClient,
    ) : UtilityOnnxExecutionBackend {
        @Inject
        constructor(
            @ApplicationContext context: Context,
            loggingPort: LoggingPort,
        ) : this(
            loggingPort = loggingPort,
            processClient = AndroidUtilityOnnxProcessClient(context),
        )

        @Volatile
        private var sessionDisabledByCrash = false

        override suspend fun generate(request: UtilityOnnxGenerationRequest): String? {
            if (sessionDisabledByCrash) {
                return null
            }
            return when (val result = processClient.execute(request)) {
                is UtilityOnnxRemoteResult.Completed -> {
                    if (result.warning != null) {
                        loggingPort.warning(TAG, result.warning)
                    }
                    result.text
                }
                is UtilityOnnxRemoteResult.ProcessDied -> {
                    sessionDisabledByCrash = true
                    loggingPort.warning(
                        TAG,
                        "Isolated utility ONNX worker crashed; disabling utility ONNX for this session: ${result.reason}",
                    )
                    null
                }
                is UtilityOnnxRemoteResult.TransportFailed -> {
                    if (result.cause != null) {
                        loggingPort.warning(
                            TAG,
                            "Isolated utility ONNX IPC failed: ${result.reason}",
                            result.cause,
                        )
                    } else {
                        loggingPort.warning(TAG, "Isolated utility ONNX IPC failed: ${result.reason}")
                    }
                    null
                }
            }
        }

        private companion object {
            const val TAG = "UtilityOnnxIsolate"
        }
    }
