package com.browntowndev.enclave.core.data.remote.telemetry

import com.browntowndev.enclave.core.data.sync.TelemetryUploadConfig
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.browntowndev.enclave.domain.qualifier.InternalTelemetryLogging
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Derives the Gen 2 `otelProxy` function base URL for [projectId] (ENC-482).
 * The project id comes from the Firebase app config already shipped with the
 * APK (`google-services.json`); it is not a credential.
 */
internal fun otlpProxyBaseUrl(projectId: String): String = "https://us-central1-$projectId.cloudfunctions.net/otelProxy"

/**
 * POSTs OTLP/HTTP JSON batches directly to the authenticated `otelProxy`
 * Firebase Cloud Function (ENC-482), which holds the Grafana ingestion key
 * server-side in Secret Manager. No Grafana credential exists in the APK:
 * the only credential on the wire is the signed-in user's Firebase ID token.
 * Replaces the ENC-354 callable transport; the callable was removed with
 * the proxy that supersedes it.
 */
@Singleton
class HttpOtlpProxyTransport
    @Inject
    constructor(
        private val client: OkHttpClient,
        private val config: TelemetryUploadConfig,
        private val proxyBaseUrl: String,
        private val idTokenProvider: FirebaseIdTokenProvider,
        @param:InternalTelemetryLogging private val loggingPort: LoggingPort,
    ) : TelemetryOtlpTransport {
        override suspend fun send(payload: String): Result<Unit> {
            if (!config.isConfigured) {
                return Result.failure(IllegalStateException("Telemetry upload is not configured"))
            }
            val token =
                try {
                    idTokenProvider.idToken()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    return failureResult(error)
                } ?: return failureResult(IOException("Telemetry upload requires a signed-in user"))
            return try {
                withContext(Dispatchers.IO) {
                    val request =
                        Request
                            .Builder()
                            .url("$proxyBaseUrl/v1/logs")
                            .header("Authorization", "Bearer $token")
                            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                            .build()
                    client.newCall(request).execute().use { response ->
                        if (response.isSuccessful) {
                            Result.success(Unit)
                        } else {
                            failureResult(IOException("Telemetry upload failed with HTTP ${response.code}"))
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failureResult(error)
            }
        }

        private fun failureResult(error: Throwable): Result<Unit> {
            val scrubbedError =
                TelemetryPiiScrubber.scrub(error.message).orEmpty()
            loggingPort.warning(
                TAG,
                "Telemetry upload failed with error: $scrubbedError",
            )
            return Result.failure(
                IOException(
                    scrubbedError.ifBlank { "Telemetry upload failed" },
                    TelemetryPiiScrubber.sanitizeThrowable(error),
                ),
            )
        }

        companion object {
            private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
            private const val TAG = "HttpOtlpProxyTransport"
        }
    }
