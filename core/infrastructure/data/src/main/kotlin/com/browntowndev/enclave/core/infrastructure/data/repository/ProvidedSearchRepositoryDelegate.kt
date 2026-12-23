package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

internal const val PROVIDED_SEARCH_TAG = "ProvidedSearch"

internal val JSON_MEDIA_TYPE = "application/json".toMediaType()

internal const val HTTP_OK = 200

internal const val HTTP_UNAUTHORIZED = 401

internal const val HTTP_PAYMENT_REQUIRED = 402

internal const val HTTP_FORBIDDEN = 403

internal const val HTTP_BAD_REQUEST = 400

internal const val HTTP_TOO_MANY_REQUESTS = 429

internal const val HTTP_SERVICE_UNAVAILABLE = 503

internal const val HTTP_NOT_FOUND = 404

internal const val MAX_ERROR_MESSAGE_CHARS = 200

internal val PROXY_ERROR_SPECS: List<ProxyErrorSpec> =
    listOf(
        ProxyErrorSpec(
            statusCodes = setOf(HTTP_UNAUTHORIZED),
            errorCode = "unauthenticated",
            exceptionCode = ProvidedSearchProxyException.CODE_UNAUTHENTICATED,
            defaultMessage = "Provided search requires a signed-in user.",
        ),
        ProxyErrorSpec(
            statusCodes = setOf(HTTP_FORBIDDEN),
            errorCode = "entitlement_required",
            exceptionCode = ProvidedSearchProxyException.CODE_ENTITLEMENT_REQUIRED,
            defaultMessage = "Enclave subscription required.",
        ),
        ProxyErrorSpec(
            statusCodes = setOf(HTTP_TOO_MANY_REQUESTS),
            errorCode = "rate_limited",
            exceptionCode = ProvidedSearchProxyException.CODE_RATE_LIMITED,
            defaultMessage = "Search rate limit exceeded. Please try again later.",
        ),
        ProxyErrorSpec(
            statusCodes = setOf(HTTP_PAYMENT_REQUIRED),
            errorCode = "allowance_exhausted",
            exceptionCode = ProvidedSearchProxyException.CODE_ALLOWANCE_EXHAUSTED,
            defaultMessage = "Monthly allowance exhausted.",
        ),
        ProxyErrorSpec(
            statusCodes = setOf(HTTP_BAD_REQUEST),
            errorCode = "invalid_request",
            exceptionCode = ProvidedSearchProxyException.CODE_INVALID_REQUEST,
            defaultMessage = "Invalid search request.",
        ),
        ProxyErrorSpec(
            statusCodes = setOf(HTTP_NOT_FOUND),
            errorCode = "credential_not_found",
            exceptionCode = ProvidedSearchProxyException.CODE_CREDENTIAL_NOT_FOUND,
            defaultMessage = "BYOK credential not found.",
        ),
        ProxyErrorSpec(
            statusCodes = setOf(HTTP_SERVICE_UNAVAILABLE),
            errorCode = "search_not_configured",
            exceptionCode = ProvidedSearchProxyException.CODE_NOT_CONFIGURED,
            defaultMessage = "Search is not configured.",
        ),
    )

internal val UPSTREAM_PROXY_ERROR_SPEC =
    ProxyErrorSpec(
        statusCodes = emptySet(),
        errorCode = "upstream_error",
        exceptionCode = ProvidedSearchProxyException.CODE_UPSTREAM_ERROR,
        defaultMessage = "Provided search upstream error.",
    )

/**
 * One row of the proxy-error mapping table: an HTTP status or a function
 * error code maps to an exception code plus the fallback message used
 * when the proxy body carries none. Rows are checked in list order, so
 * precedence matches the former `when` chain exactly.
 */
internal data class ProxyErrorSpec(
    val statusCodes: Set<Int>,
    val errorCode: String,
    val exceptionCode: String,
    val defaultMessage: String,
)

internal class ProvidedSearchRepositoryDelegate(
    private val okHttpClient: OkHttpClient,
    private val tokenPort: ProvidedInferenceTokenPort,
    private val endpointsPort: ProvidedEndpointsPort,
    private val loggingPort: LoggingPort,
) {
    suspend fun execute(
        functionName: String,
        bodyJson: String,
        credentialId: String? = null,
        mapBody: (String) -> String,
    ): String {
        val (status, body) =
            postCall(functionName, withCredentialId(bodyJson, credentialId)).getOrThrow()
        if (status != HTTP_OK) {
            throw proxyError(status, body)
        }
        return mapOutcome(body, mapBody).getOrThrow()
    }

    suspend fun postCall(
        functionName: String,
        bodyJson: String,
    ): Result<Pair<Int, String>> {
        val idToken =
            tokenPort.idToken()?.takeIf { it.isNotBlank() }
                ?: return Result.failure(
                    ProvidedSearchProxyException(
                        ProvidedSearchProxyException.CODE_UNAUTHENTICATED,
                        "Provided search requires a signed-in user.",
                    ),
                )
        val endpoint =
            endpointsPort.url(functionName)?.takeIf { it.isNotBlank() }
                ?: return Result.failure(
                    ProvidedSearchProxyException(
                        ProvidedSearchProxyException.CODE_NOT_CONFIGURED,
                        "Provided search endpoint is not configured.",
                    ),
                )
        val request =
            Request
                .Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $idToken")
                .header("Accept", "application/json")
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
        return try {
            Result.success(
                withContext(Dispatchers.IO) {
                    okHttpClient.newCall(request).execute().use { response ->
                        response.code to response.body.string()
                    }
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            loggingPort.warning(PROVIDED_SEARCH_TAG, "Provided search request failed: ${e.message}")
            Result.failure(
                ProvidedSearchProxyException(
                    ProvidedSearchProxyException.CODE_NETWORK_ERROR,
                    "Provided search network error: ${e.message}",
                    e,
                ),
            )
        }
    }

    fun mapOutcome(
        body: String,
        mapBody: (String) -> String,
    ): Result<String> =
        try {
            Result.success(mapBody(body))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loggingPort.warning(PROVIDED_SEARCH_TAG, "Provided search malformed response: ${e.message}")
            Result.failure(
                ProvidedSearchProxyException(
                    ProvidedSearchProxyException.CODE_UPSTREAM_ERROR,
                    "Provided search upstream returned a malformed response.",
                    e,
                ),
            )
        }

    /**
     * ENC-1162: the BYOK branch envelope. `credentialId` rides beside
     * the operation fields; the body is otherwise identical to the
     * Provided-branch request. Null keeps today's bytes untouched.
     */
    fun withCredentialId(
        bodyJson: String,
        credentialId: String?,
    ): String {
        if (credentialId == null) return bodyJson
        val root = Json.parseToJsonElement(bodyJson) as? JsonObject ?: return bodyJson
        return buildJsonObject {
            root.forEach { (key, value) -> put(key, value) }
            put("credentialId", credentialId)
        }.toString()
    }

    fun proxyError(
        status: Int,
        body: String,
    ): ProvidedSearchProxyException {
        val (code, message) = parseErrorBody(body)
        loggingPort.warning(PROVIDED_SEARCH_TAG, "Provided search HTTP $status code=$code")
        val spec =
            PROXY_ERROR_SPECS.firstOrNull { status in it.statusCodes || code == it.errorCode }
                ?: UPSTREAM_PROXY_ERROR_SPEC
        return ProvidedSearchProxyException(
            spec.exceptionCode,
            message.ifBlank { spec.defaultMessage },
        )
    }

    fun parseErrorBody(body: String): Pair<String, String> {
        if (body.isBlank()) return "" to ""
        val root =
            try {
                Json.parseToJsonElement(body) as? JsonObject
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.debug(PROVIDED_SEARCH_TAG, "Failed to parse Provided search error body: ${e.message}")
                null
            } ?: return "" to ""
        val error = root["error"] as? JsonObject
        val code = (error?.get("code") as? JsonPrimitive)?.contentOrNull.orEmpty()
        val message =
            (error?.get("message") as? JsonPrimitive)
                ?.contentOrNull
                .orEmpty()
                .take(MAX_ERROR_MESSAGE_CHARS)
        return code to message
    }
}
