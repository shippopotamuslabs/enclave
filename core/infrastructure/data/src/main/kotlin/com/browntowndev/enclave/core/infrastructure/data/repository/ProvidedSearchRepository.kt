package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.PROVIDED_EXA_CONTENTS_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_EXA_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_WEB_EXTRACT_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_WEB_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_X_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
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
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Distinct proxy-failure kinds for Provided search (ENC-1156), mapped
 * from the function error vocabulary (`unauthenticated`,
 * `entitlement_required`, `rate_limited`, `allowance_exhausted`,
 * `invalid_request`, `search_not_configured`, `upstream_error`, plus
 * the ENC-1162 BYOK-branch `credential_not_found`) plus
 * client-side `network_error` / `not_configured`. Tool executors catch
 * this ahead of the BYOK upstream surface so auth, entitlement,
 * allowance, and upstream failures stay distinguishable in the tool
 * result instead of collapsing into one network-error string.
 */
class ProvidedSearchProxyException(
    val code: String,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    companion object {
        const val CODE_UNAUTHENTICATED = "unauthenticated"
        const val CODE_ENTITLEMENT_REQUIRED = "entitlement_required"
        const val CODE_RATE_LIMITED = "rate_limited"
        const val CODE_ALLOWANCE_EXHAUSTED = "allowance_exhausted"
        const val CODE_INVALID_REQUEST = "invalid_request"
        const val CODE_NOT_CONFIGURED = "not_configured"
        const val CODE_NETWORK_ERROR = "network_error"
        const val CODE_UPSTREAM_ERROR = "upstream_error"
        const val CODE_CREDENTIAL_NOT_FOUND = "credential_not_found"
    }
}

/**
 * One row of the proxy-error mapping table: an HTTP status or a function
 * error code maps to an exception code plus the fallback message used
 * when the proxy body carries none. Rows are checked in list order, so
 * precedence matches the former `when` chain exactly.
 */
private data class ProxyErrorSpec(
    val statusCodes: Set<Int>,
    val errorCode: String,
    val exceptionCode: String,
    val defaultMessage: String,
)

@Serializable
private data class ProxyQueryRequest(
    val query: String,
)

@Serializable
private data class ProxyTavilyExtractRequest(
    val urls: List<String>,
    val extract_depth: String,
    val format: String,
)

@Serializable
private data class ProxyUrlsRequest(
    val urls: List<String>,
)

@Serializable
private data class ProxyXSearchRequest(
    val query: String,
    val sortOrder: String,
)

/**
 * HTTP client for the Provided search functions (ENC-1156). Calls the
 * user-authed proxy endpoints with the Firebase ID token from
 * [ProvidedInferenceTokenPort] and maps the raw upstream JSON through
 * the existing BYOK repositories' response mapping, so proxy and
 * direct results share one mapped tool-result shape. The mapping
 * seams are the repositories' internal `map*` functions, reused
 * unchanged; this client owns only routing-adjacent transport and
 * error classification. Never logs the ID token.
 */
@Singleton
open class ProvidedSearchRepository
    @Inject
    constructor(
        private val okHttpClient: OkHttpClient,
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointsPort: ProvidedEndpointsPort,
        private val loggingPort: LoggingPort,
        private val tavilySearchRepository: TavilySearchRepository,
        private val exaSearchRepository: ExaSearchRepository,
        private val xSearchRepository: XSearchRepository,
    ) {
        companion object {
            private const val TAG = "ProvidedSearch"
            private val JSON_MEDIA_TYPE = "application/json".toMediaType()
            private const val HTTP_OK = 200
            private const val HTTP_UNAUTHORIZED = 401
            private const val HTTP_PAYMENT_REQUIRED = 402
            private const val HTTP_FORBIDDEN = 403
            private const val HTTP_BAD_REQUEST = 400
            private const val HTTP_TOO_MANY_REQUESTS = 429
            private const val HTTP_SERVICE_UNAVAILABLE = 503
            private const val HTTP_NOT_FOUND = 404
            private const val MAX_ERROR_MESSAGE_CHARS = 200

            private val PROXY_ERROR_SPECS: List<ProxyErrorSpec> =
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

            private val UPSTREAM_PROXY_ERROR_SPEC =
                ProxyErrorSpec(
                    statusCodes = emptySet(),
                    errorCode = "upstream_error",
                    exceptionCode = ProvidedSearchProxyException.CODE_UPSTREAM_ERROR,
                    defaultMessage = "Provided search upstream error.",
                )
        }

        /**
         * Whether a proxy call can be attempted at all: a user is
         * signed in (ID token present). Executors use this as the
         * signed-out gate — no token means no proxy search and the
         * existing BYOK/local path runs instead.
         */
        open suspend fun isAvailable(): Boolean = tokenPort.idToken()?.isNotBlank() == true

        open suspend fun tavilySearch(
            query: String,
            credentialId: String? = null,
        ): String =
            execute(
                functionName = PROVIDED_WEB_SEARCH_FUNCTION,
                bodyJson = Json.encodeToString(ProxyQueryRequest(query)),
                credentialId = credentialId,
            ) { body -> tavilySearchRepository.mapResponse(query, body) }

        open suspend fun tavilyExtract(
            urls: List<String>,
            extractDepth: String,
            format: String,
            credentialId: String? = null,
        ): String =
            execute(
                functionName = PROVIDED_WEB_EXTRACT_FUNCTION,
                bodyJson =
                    Json.encodeToString(
                        ProxyTavilyExtractRequest(urls, extractDepth, format),
                    ),
                credentialId = credentialId,
            ) { body -> tavilySearchRepository.mapExtractResponse(body) }

        open suspend fun exaSearch(
            query: String,
            credentialId: String? = null,
        ): String =
            execute(
                functionName = PROVIDED_EXA_SEARCH_FUNCTION,
                bodyJson = Json.encodeToString(ProxyQueryRequest(query)),
                credentialId = credentialId,
            ) { body -> exaSearchRepository.mapSearchResponse(query, body) }

        open suspend fun exaExtract(
            urls: List<String>,
            credentialId: String? = null,
        ): String =
            execute(
                functionName = PROVIDED_EXA_CONTENTS_FUNCTION,
                bodyJson = Json.encodeToString(ProxyUrlsRequest(urls)),
                credentialId = credentialId,
            ) { body -> exaSearchRepository.mapContentsResponse(body) }

        open suspend fun xSearch(
            query: String,
            sortOrder: String,
            credentialId: String? = null,
        ): String =
            execute(
                functionName = PROVIDED_X_SEARCH_FUNCTION,
                bodyJson = Json.encodeToString(ProxyXSearchRequest(query, sortOrder)),
                credentialId = credentialId,
            ) { body -> xSearchRepository.mapResponse(body) }

        private suspend fun execute(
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

        private suspend fun postCall(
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
                loggingPort.warning(TAG, "Provided search request failed: ${e.message}")
                Result.failure(
                    ProvidedSearchProxyException(
                        ProvidedSearchProxyException.CODE_NETWORK_ERROR,
                        "Provided search network error: ${e.message}",
                        e,
                    ),
                )
            }
        }

        private fun mapOutcome(
            body: String,
            mapBody: (String) -> String,
        ): Result<String> =
            try {
                Result.success(mapBody(body))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.warning(TAG, "Provided search malformed response: ${e.message}")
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
        private fun withCredentialId(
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

        private fun proxyError(
            status: Int,
            body: String,
        ): ProvidedSearchProxyException {
            val (code, message) = parseErrorBody(body)
            loggingPort.warning(TAG, "Provided search HTTP $status code=$code")
            val spec =
                PROXY_ERROR_SPECS.firstOrNull { status in it.statusCodes || code == it.errorCode }
                    ?: UPSTREAM_PROXY_ERROR_SPEC
            return ProvidedSearchProxyException(
                spec.exceptionCode,
                message.ifBlank { spec.defaultMessage },
            )
        }

        private fun parseErrorBody(body: String): Pair<String, String> {
            if (body.isBlank()) return "" to ""
            val root =
                try {
                    Json.parseToJsonElement(body) as? JsonObject
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    loggingPort.debug(TAG, "Failed to parse Provided search error body: ${e.message}")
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
