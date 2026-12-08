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

/**
 * Derives the `otelProxy` function base URL for [projectId] (ENC-482).
 * The project id comes from the Firebase app config already shipped with the
 * APK (`google-services.json`); it is not a credential.
 *
 * The canonical Gen 2 host (`*.a.run.app`) contains a deploy-assigned hash
 * suffix that cannot be derived client-side, so requests go through the
 * `cloudfunctions.net` alias and this transport follows any alias
 * canonicalization redirect itself (see [HttpOtlpProxyTransport]).
 */
internal fun otlpProxyBaseUrl(projectId: String): String =
    "https://us-central1-$projectId.cloudfunctions.net/otelProxy"

/**
 * POSTs OTLP/HTTP JSON batches directly to the authenticated `otelProxy`
 * Firebase Cloud Function (ENC-482), which holds the Grafana ingestion key
 * server-side in Secret Manager. No Grafana credential exists in the APK:
 * the only credential on the wire is the signed-in user's Firebase ID token.
 * Replaces the ENC-354 callable transport; the callable was removed with
 * the proxy that supersedes it.
 *
 * Plain manually-constructed type: DataModule's provider supplies the
 * qualified telemetry OkHttpClient, proxy URL, and token provider, none of
 * which Hilt can construct on its own.
 *
 * The injected client never auto-follows redirects
 * (`followRedirects(false)`). If the alias answers with a redirect, this
 * transport re-issues the POST to the `Location` with the same body and
 * Authorization header (bounded hops), instead of letting OkHttp downgrade
 * the method or strip the token on a cross-host redirect.
 */
class HttpOtlpProxyTransport(
    private val client: OkHttpClient,
    private val config: TelemetryUploadConfig,
    private val proxyBaseUrl: String,
    private val idTokenProvider: FirebaseIdTokenProvider,
    @InternalTelemetryLogging private val loggingPort: LoggingPort,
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
                executePost(payload, token)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failureResult(error)
        }
    }

    private fun executePost(
        payload: String,
        token: String,
    ): Result<Unit> {
        var url = "$proxyBaseUrl/v1/logs"
        var hops = 0
        while (true) {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            val response = client.newCall(request).execute()
            val location = response.header("Location")
            if (response.code in REDIRECT_CODES && location != null && hops < MAX_REDIRECTS) {
                val nextUrl = response.request.url.resolve(location)?.toString()
                response.close()
                if (nextUrl == null) {
                    return failureResult(IOException("Telemetry upload failed with HTTP ${response.code}"))
                }
                url = nextUrl
                hops++
                continue
            }
            return response.use { resp ->
                if (resp.isSuccessful) {
                    Result.success(Unit)
                } else {
                    failureResult(IOException("Telemetry upload failed with HTTP ${resp.code}"))
                }
            }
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
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val MAX_REDIRECTS = 3
        private const val TAG = "HttpOtlpProxyTransport"
    }
}
