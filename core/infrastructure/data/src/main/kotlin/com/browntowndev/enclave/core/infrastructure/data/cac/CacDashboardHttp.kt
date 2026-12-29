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

    suspend fun getBytes(path: String): CacDashboardBytesCall = executeBytes("GET", path)

    /** POST ack (ENC-1091): Body only when the daemon answers the expected code (201). */
    suspend fun postExpecting(
        path: String,
        expectedCode: Int,
    ): CacDashboardBytesCall {
        val first = postExpectingAttempt(path, expectedCode, forceRefresh = false)
        if (first is CacDashboardBytesCall.Http && first.code == HTTP_UNAUTHORIZED) {
            return postExpectingAttempt(path, expectedCode, forceRefresh = true)
        }
        return first
    }

    private suspend fun postExpectingAttempt(
        path: String,
        expectedCode: Int,
        forceRefresh: Boolean,
    ): CacDashboardBytesCall {
        val request =
            when (val built = buildRequest("POST", path, forceRefresh = forceRefresh)) {
                is BuiltRequest.Ready -> built.request
                is BuiltRequest.Failed -> return CacDashboardBytesCall.Failed(built.diagnostic)
            }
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

    private sealed interface BuiltRequest {
        data class Ready(
            val request: Request,
        ) : BuiltRequest

        data class Failed(
            val diagnostic: CacConnectionDiagnostic,
        ) : BuiltRequest
    }

    private suspend fun buildRequest(
        method: String,
        path: String,
        jsonBody: String = "",
        forceRefresh: Boolean = false,
    ): BuiltRequest {
        val token =
            try {
                endpointResolver.dashboardBearerToken(forceRefresh)
            } catch (error: CacRemoteException) {
                return BuiltRequest.Failed(error.toConnectionDiagnostic())
            }
        val base =
            endpointResolver.dashboardBaseUrl()
                ?: return BuiltRequest.Failed(CacRemoteException.NotConfigured.toConnectionDiagnostic())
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
        return BuiltRequest.Ready(request)
    }

    private suspend fun executeBytes(
        method: String,
        path: String,
        jsonBody: String = "",
    ): CacDashboardBytesCall {
        // ENC-1312: a 401 retries exactly once with a force-refreshed ID
        // token, so a stale cached token self-heals without user action.
        val first = executeBytesAttempt(method, path, jsonBody, forceRefresh = false)
        if (first is CacDashboardBytesCall.Http && first.code == HTTP_UNAUTHORIZED) {
            return executeBytesAttempt(method, path, jsonBody, forceRefresh = true)
        }
        return first
    }

    private suspend fun executeBytesAttempt(
        method: String,
        path: String,
        jsonBody: String,
        forceRefresh: Boolean,
    ): CacDashboardBytesCall {
        val request =
            when (val built = buildRequest(method, path, jsonBody, forceRefresh)) {
                is BuiltRequest.Ready -> built.request
                is BuiltRequest.Failed -> return CacDashboardBytesCall.Failed(built.diagnostic)
            }
        return when (val result = executeCacHttpBytes(okHttpClient.newCall(request))) {
            is CacHttpBytesCallResult.Success -> CacDashboardBytesCall.Body(result.bytes, result.contentType)
            is CacHttpBytesCallResult.HttpError ->
                CacDashboardBytesCall.Http(result.code, result.body, OperationErrorType.fromHttpStatus(result.code))
            is CacHttpBytesCallResult.Failure -> CacDashboardBytesCall.Failed(result.diagnostic)
        }
    }

    private suspend fun execute(
        method: String,
        path: String,
        jsonBody: String = "",
    ): CacDashboardCall =
        when (val result = executeBytes(method, path, jsonBody)) {
            is CacDashboardBytesCall.Body -> CacDashboardCall.Body(result.bytes.toString(Charsets.UTF_8))
            is CacDashboardBytesCall.Http -> CacDashboardCall.Http(result.code, result.body, result.errorType)
            is CacDashboardBytesCall.Failed -> CacDashboardCall.Failed(result.diagnostic)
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
