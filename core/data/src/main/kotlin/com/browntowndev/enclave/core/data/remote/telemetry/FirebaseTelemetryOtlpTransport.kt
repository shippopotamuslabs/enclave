package com.browntowndev.enclave.core.data.remote.telemetry

import com.browntowndev.enclave.core.data.sync.TelemetryUploadConfig
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.browntowndev.enclave.domain.qualifier.InternalTelemetryLogging
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Proxies OTLP telemetry batches through the authenticated, rate-limited `uploadTelemetryBatch`
 * Firebase Cloud Function so no static OTLP credentials live in the APK.
 */
@Singleton
class FirebaseTelemetryOtlpTransport
    @Inject
    constructor(
        private val firebaseFunctions: FirebaseFunctions,
        private val config: TelemetryUploadConfig,
        @param:InternalTelemetryLogging private val loggingPort: LoggingPort,
    ) : TelemetryOtlpTransport {
        override suspend fun send(payload: String): Result<Unit> {
            if (!config.isConfigured) {
                return Result.failure(IllegalStateException("Telemetry upload is not configured"))
            }
            return withContext(Dispatchers.IO) {
                runCatching {
                    firebaseFunctions
                        .getHttpsCallable(CALLABLE_NAME)
                        .call(mapOf(REQUEST_PAYLOAD to payload))
                        .await()
                }.fold(
                    onSuccess = { Result.success(Unit) },
                    onFailure = { error ->
                        val scrubbedError = TelemetryPiiScrubber.scrub(error.message).orEmpty()
                        loggingPort.warning(
                            TAG,
                            "Telemetry upload failed with error: $scrubbedError",
                        )
                        if (error is IOException) {
                            Result.failure(
                                IOException(
                                    scrubbedError.ifBlank { "Telemetry upload failed" },
                                    error.cause?.let(TelemetryPiiScrubber::sanitizeThrowable),
                                ),
                            )
                        } else {
                            Result.failure(
                                IOException(
                                    scrubbedError.ifBlank { "Telemetry upload failed" },
                                    TelemetryPiiScrubber.sanitizeThrowable(error),
                                ),
                            )
                        }
                    },
                )
            }
        }

        companion object {
            const val CALLABLE_NAME = "uploadTelemetryBatch"
            private const val REQUEST_PAYLOAD = "payload"
            private const val TAG = "FirebaseTelemetryOtlpTransport"
        }
    }
