package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

internal const val HTTP_BAD_REQUEST = 400
internal const val HTTP_UNAUTHORIZED = 401
internal const val HTTP_NOT_FOUND = 404
internal const val HTTP_CONFLICT = 409
internal const val HTTP_PAYLOAD_TOO_LARGE = 413

internal fun encodeDashboardPathSegment(value: String): String =
    when (value) {
        "." -> "%2E"
        ".." -> "%2E%2E"
        else -> URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
    }

/** Outcome of one dashboard Management API call after token acquisition. */
internal sealed interface CacDashboardCall {
    data class Body(
        val body: String,
    ) : CacDashboardCall

    data class Http(
        val code: Int,
        val body: String,
        val errorType: OperationErrorType,
    ) : CacDashboardCall

    data class Failed(
        val diagnostic: CacConnectionDiagnostic,
    ) : CacDashboardCall
}

/**
 * Shared dashboard HTTP execution for Management API ports (ENC-1024 / ENC-1070).
 * Auth is the Firebase ID token; tenant id is never sent as a query param.
 */
internal class CacDashboardHttp(
    private val okHttpClient: OkHttpClient,
    private val endpointResolver: CacEndpointResolver,
) {
    suspend fun get(path: String): CacDashboardCall = execute("GET", path)

    suspend fun post(path: String): CacDashboardCall = execute("POST", path)

    suspend fun postJson(
        path: String,
        jsonBody: String,
    ): CacDashboardCall = execute("POST", path, jsonBody)

    suspend fun getBytes(path: String): CacDashboardBytesCall {
        val request = buildRequest("GET", path) ?: return bytesNotConfigured()
        return when (val result = executeCacHttpBytes(okHttpClient.newCall(request))) {
            is CacHttpBytesCallResult.Success -> CacDashboardBytesCall.Body(result.bytes, result.contentType)
            is CacHttpBytesCallResult.HttpError ->
                CacDashboardBytesCall.Http(result.code, result.body, OperationErrorType.fromHttpStatus(result.code))
            is CacHttpBytesCallResult.Failure -> CacDashboardBytesCall.Failed(result.diagnostic)
        }
    }

    /** POST ack (ENC-1091): Body only when the daemon answers the expected code (201). */
    suspend fun postExpecting(
        path: String,
        expectedCode: Int,
    ): CacDashboardBytesCall {
        val request = buildRequest("POST", path) ?: return bytesNotConfigured()
        return when (val result = executeCacHttpBytes(okHttpClient.newCall(request))) {
            is CacHttpBytesCallResult.Success ->
                if (result.code == expectedCode) {
                    CacDashboardBytesCall.Body(result.bytes, result.contentType)
                } else {
                    CacDashboardBytesCall.Http(result.code, "", OperationErrorType.fromHttpStatus(result.code))
                }
            is CacHttpBytesCallResult.HttpError ->
                CacDashboardBytesCall.Http(result.code, result.body, OperationErrorType.fromHttpStatus(result.code))
            is CacHttpBytesCallResult.Failure -> CacDashboardBytesCall.Failed(result.diagnostic)
        }
    }

    private fun bytesNotConfigured(): CacDashboardBytesCall.Failed =
        CacDashboardBytesCall.Failed(CacConnectionDiagnostic.NOT_CONFIGURED)

    private suspend fun buildRequest(
        method: String,
        path: String,
        jsonBody: String = "",
    ): Request? {
        val token =
            try {
                endpointResolver.dashboardBearerToken()
            } catch (_: CacRemoteException) {
                return null
            }
        val base = endpointResolver.dashboardBaseUrl() ?: return null
        val builder =
            Request
                .Builder()
                .url(base.trimEnd('/') + path)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
        return if (method == "POST") {
            builder.post(jsonBody.toRequestBody("application/json".toMediaType())).build()
        } else {
            builder.get().build()
        }
    }

    private suspend fun execute(
        method: String,
        path: String,
        jsonBody: String = "",
    ): CacDashboardCall {
        val token =
            try {
                endpointResolver.dashboardBearerToken()
            } catch (error: CacRemoteException) {
                return CacDashboardCall.Failed(error.toConnectionDiagnostic())
            }
        val base =
            endpointResolver.dashboardBaseUrl()
                ?: return CacDashboardCall.Failed(CacRemoteException.NotConfigured.toConnectionDiagnostic())
        val builder =
            Request
                .Builder()
                .url(base.trimEnd('/') + path)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
        val request =
            if (method == "POST") {
                builder.post(jsonBody.toRequestBody("application/json".toMediaType())).build()
            } else {
                builder.get().build()
            }
        return when (val result = executeCacHttp(okHttpClient.newCall(request))) {
            is CacHttpCallResult.Success -> CacDashboardCall.Body(result.body)
            is CacHttpCallResult.HttpError ->
                CacDashboardCall.Http(result.code, result.body, OperationErrorType.fromHttpStatus(result.code))
            is CacHttpCallResult.Failure -> CacDashboardCall.Failed(result.diagnostic)
        }
    }
}

/** Outcome of one binary dashboard call after token acquisition. */
internal sealed interface CacDashboardBytesCall {
    data class Body(
        val bytes: ByteArray,
        val contentType: String?,
    ) : CacDashboardBytesCall

    data class Http(
        val code: Int,
        val body: String,
        val errorType: OperationErrorType,
    ) : CacDashboardBytesCall

    data class Failed(
        val diagnostic: CacConnectionDiagnostic,
    ) : CacDashboardBytesCall
}

/** Unwraps a dashboard call to its body, mapping HTTP and transport failures to exceptions. */
internal fun CacDashboardCall.unwrapOrThrow(
    name: String,
    conflictAsState: Boolean = false,
): String =
    when (this) {
        is CacDashboardCall.Body -> body
        is CacDashboardCall.Http -> throw mapDashboardHttpError(name, this, conflictAsState)
        is CacDashboardCall.Failed -> throw diagnostic.toRemoteException()
    }

internal fun mapDashboardHttpError(
    name: String,
    result: CacDashboardCall.Http,
    conflictAsState: Boolean,
): Throwable {
    val message = parseErrorMessage(result.body)
    return when {
        conflictAsState && result.code == HTTP_CONFLICT ->
            IllegalStateException(message ?: "Revision conflict for '$name'")
        conflictAsState && result.code == HTTP_NOT_FOUND ->
            IllegalStateException(message ?: "Environment '$name' not found")
        result.code == HTTP_UNAUTHORIZED -> CacRemoteException.Unauthorized
        else -> CacRemoteException.DaemonError(message ?: "HTTP ${result.code}")
    }
}

internal fun CacConnectionDiagnostic.toRemoteException(): CacRemoteException =
    when (this) {
        CacConnectionDiagnostic.NOT_CONFIGURED -> CacRemoteException.NotConfigured
        CacConnectionDiagnostic.INVALID_URL -> CacRemoteException.InvalidUrl
        CacConnectionDiagnostic.UNAUTHORIZED -> CacRemoteException.Unauthorized
        CacConnectionDiagnostic.UNREACHABLE -> CacRemoteException.Unreachable()
        CacConnectionDiagnostic.NOT_MCP_ENDPOINT -> CacRemoteException.NotMcpEndpoint
        else -> CacRemoteException.TransportIo()
    }
