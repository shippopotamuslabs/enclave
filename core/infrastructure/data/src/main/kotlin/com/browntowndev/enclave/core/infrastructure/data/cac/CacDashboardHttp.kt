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
    private val baseUrl: String,
) {
    suspend fun get(path: String): CacDashboardCall = execute("GET", path)

    suspend fun post(path: String): CacDashboardCall = execute("POST", path)

    suspend fun postJson(
        path: String,
        jsonBody: String,
    ): CacDashboardCall = execute("POST", path, jsonBody)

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
        val builder =
            Request.Builder()
                .url(baseUrl.trimEnd('/') + path)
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
