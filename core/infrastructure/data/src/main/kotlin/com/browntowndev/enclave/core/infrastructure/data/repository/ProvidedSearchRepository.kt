package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.PROVIDED_EXA_CONTENTS_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_EXA_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_WEB_EXTRACT_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_WEB_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_X_SEARCH_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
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
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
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
        private val delegate =
            ProvidedSearchRepositoryDelegate(
                okHttpClient = okHttpClient,
                tokenPort = tokenPort,
                endpointsPort = endpointsPort,
                loggingPort = loggingPort,
            )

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
            delegate.execute(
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
            delegate.execute(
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
            delegate.execute(
                functionName = PROVIDED_EXA_SEARCH_FUNCTION,
                bodyJson = Json.encodeToString(ProxyQueryRequest(query)),
                credentialId = credentialId,
            ) { body -> exaSearchRepository.mapSearchResponse(query, body) }

        open suspend fun exaExtract(
            urls: List<String>,
            credentialId: String? = null,
        ): String =
            delegate.execute(
                functionName = PROVIDED_EXA_CONTENTS_FUNCTION,
                bodyJson = Json.encodeToString(ProxyUrlsRequest(urls)),
                credentialId = credentialId,
            ) { body -> exaSearchRepository.mapContentsResponse(body) }

        open suspend fun xSearch(
            query: String,
            sortOrder: String,
            credentialId: String? = null,
        ): String =
            delegate.execute(
                functionName = PROVIDED_X_SEARCH_FUNCTION,
                bodyJson = Json.encodeToString(ProxyXSearchRequest(query, sortOrder)),
                credentialId = credentialId,
            ) { body -> xSearchRepository.mapResponse(body) }
    }
