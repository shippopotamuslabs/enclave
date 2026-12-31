package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.typedSignalOperationErrorType
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Bounded error type for a tool exception escaping a routed executor
 * (ENC-1186): provider/catalog causes keep the shared discovery mapping,
 * upstream wraps keep their typed network signal, CAC causes keep the chat
 * mapping, and typed local signals map directly. Unmappable exceptions fall
 * back to the concrete HTTP_5XX bucket (same no-generic-bucket rule as the
 * presentation discovery/local mappers). This module cannot depend on
 * `:core:presentation:ui`, so the tables mirror `DiscoveryFailureErrorType`
 * and the chat CAC table there against the same domain helpers.
 */
internal fun toolExceptionErrorType(error: Throwable): OperationErrorType =
    when (error) {
        is ApiModelCatalogException -> catalogFailureErrorType(error.errorCode)
        is ProvidedInferenceException -> providedInferenceErrorType(error)
        is ProvidedSearchProxyException -> providedSearchProxyErrorType(error.code)
        is UpstreamProviderException ->
            typedSignalOperationErrorType(error) ?: OperationErrorType.NETWORK_OFFLINE
        is CacRemoteException -> cacRemoteErrorType(error)
        is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
        is SecurityException -> OperationErrorType.AUTH_UNAUTHENTICATED
        is FileNotFoundException, is NoSuchElementException -> OperationErrorType.RESOURCE_NOT_FOUND
        else -> typedSignalOperationErrorType(error) ?: OperationErrorType.HTTP_5XX
    }

/**
 * Bounded error type for a soft tool failure code extracted from the result
 * JSON (ENC-1186): CAC codes map by their typed enum, Provided-search proxy
 * codes by the proxy table, and the composite/extract literal codes by their
 * closest taxonomy type. A missing or unrecognized code falls back to the
 * concrete HTTP_5XX bucket.
 */
internal fun toolSoftFailureErrorType(code: String?): OperationErrorType {
    val cacCode = CacToolErrorCode.entries.firstOrNull { it.code == code }
    if (cacCode != null) return cacSoftFailureErrorType(cacCode)
    // MediaToolExecutor IOException paths emit this stable prefix; its other
    // failure messages are free-form provider text and fall through below.
    if (code?.startsWith("Network error:") == true) return OperationErrorType.NETWORK_OFFLINE
    return when (code) {
        // X lookups with no Provided function (CompositeToolExecutor).
        "unsupported" -> OperationErrorType.RESOURCE_NOT_FOUND
        // web_extract blocked-URL result (ExtractToolExecutorImpl).
        "url_not_allowed" -> OperationErrorType.VALIDATION_FAILED
        else -> providedSearchProxyErrorType(code)
    }
}

/**
 * Bounded error type for a media generation failure (ENC-1230), by
 * precedence: an [IOException] in the cause chain, then typed signals
 * ([SecurityException], [UnsupportedOperationException],
 * [IllegalArgumentException]), then the first parenthesized code token in
 * the message (ProvidedMediaClient format), then free-text markers from
 * non-Provided producers; anything else is HTTP_5XX. An unrecognized
 * parenthesized token falls through to the free-text markers. The type
 * rides telemetry only; the user-facing error JSON keeps the original
 * message.
 */
private val MEDIA_MISSING_API_KEY_MARKERS =
    listOf(
        "key_not_provisioned",
        "provided_key_not_provisioned",
        "(unauthenticated)",
        "requires sign-in",
        "API key",
    )

private val MEDIA_NOT_CONFIGURED_MARKERS =
    listOf(
        "(not_configured)",
        "not configured",
        "model selected",
        "provider assigned",
        "model assigned",
        "provider not found",
    )

internal fun mediaSoftFailureErrorType(error: Throwable): OperationErrorType =
    when {
        causeChainContainsIOException(error) -> OperationErrorType.NETWORK_OFFLINE
        error is SecurityException -> OperationErrorType.AUTH_UNAUTHENTICATED
        error is UnsupportedOperationException -> OperationErrorType.RESOURCE_NOT_FOUND
        error is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
        else ->
            error.message.orEmpty().let { message ->
                mediaParenthesizedCodeErrorType(message)
                    ?: when {
                        "does not support" in message -> OperationErrorType.VALIDATION_FAILED
                        MEDIA_MISSING_API_KEY_MARKERS.any { it in message } ->
                            OperationErrorType.AUTH_UNAUTHENTICATED
                        MEDIA_NOT_CONFIGURED_MARKERS.any { it in message } ->
                            OperationErrorType.RESOURCE_NOT_FOUND
                        else -> OperationErrorType.HTTP_5XX
                    }
            }
    }

private fun causeChainContainsIOException(error: Throwable): Boolean {
    val seen = mutableSetOf<Throwable>()
    var current: Throwable? = error
    while (current != null && seen.add(current)) {
        if (current is IOException) return true
        current = current.cause
    }
    return false
}

private fun mediaParenthesizedCodeErrorType(message: String): OperationErrorType? {
    val openIndex = message.indexOf('(')
    if (openIndex < 0) return null
    val closeIndex = message.indexOf(')', startIndex = openIndex + 1)
    if (closeIndex < 0) return null
    val code = message.substring(openIndex + 1, closeIndex).trim()
    return when (code) {
        "key_not_provisioned", "provided_key_not_provisioned" -> OperationErrorType.AUTH_UNAUTHENTICATED
        "allowance_exceeded" -> OperationErrorType.HTTP_4XX
        ProvidedSearchProxyException.CODE_UNAUTHENTICATED,
        ProvidedSearchProxyException.CODE_ENTITLEMENT_REQUIRED,
        ProvidedSearchProxyException.CODE_RATE_LIMITED,
        ProvidedSearchProxyException.CODE_ALLOWANCE_EXHAUSTED,
        ProvidedSearchProxyException.CODE_INVALID_REQUEST,
        ProvidedSearchProxyException.CODE_NOT_CONFIGURED,
        ProvidedSearchProxyException.CODE_UPSTREAM_ERROR,
        -> providedSearchProxyErrorType(code)
        else -> null
    }
}

/** Bounded type for a Provided-search proxy error code (ENC-1186). */
internal fun providedSearchProxyErrorType(code: String?): OperationErrorType =
    when (code) {
        ProvidedSearchProxyException.CODE_UNAUTHENTICATED -> OperationErrorType.AUTH_UNAUTHENTICATED
        ProvidedSearchProxyException.CODE_ENTITLEMENT_REQUIRED -> OperationErrorType.AUTH_NOT_ENTITLED
        ProvidedSearchProxyException.CODE_RATE_LIMITED -> OperationErrorType.RATE_LIMITED
        ProvidedSearchProxyException.CODE_ALLOWANCE_EXHAUSTED -> OperationErrorType.HTTP_4XX
        ProvidedSearchProxyException.CODE_INVALID_REQUEST -> OperationErrorType.VALIDATION_FAILED
        ProvidedSearchProxyException.CODE_NOT_CONFIGURED,
        ProvidedSearchProxyException.CODE_CREDENTIAL_NOT_FOUND,
        -> OperationErrorType.RESOURCE_NOT_FOUND
        ProvidedSearchProxyException.CODE_NETWORK_ERROR -> OperationErrorType.NETWORK_OFFLINE
        ProvidedSearchProxyException.CODE_UPSTREAM_ERROR -> OperationErrorType.HTTP_5XX
        else -> OperationErrorType.HTTP_5XX
    }

private fun cacSoftFailureErrorType(code: CacToolErrorCode): OperationErrorType =
    when (code) {
        CacToolErrorCode.CAC_UNAUTHORIZED -> OperationErrorType.AUTH_UNAUTHENTICATED
        CacToolErrorCode.CAC_NOT_CONFIGURED, CacToolErrorCode.NO_ACTIVE_CODING_SESSION ->
            OperationErrorType.RESOURCE_NOT_FOUND
        CacToolErrorCode.CAC_UNREACHABLE -> OperationErrorType.NETWORK_OFFLINE
        CacToolErrorCode.INVALID_PATH,
        CacToolErrorCode.INVALID_ARGUMENT,
        CacToolErrorCode.CAC_INVALID_CONFIGURATION,
        -> OperationErrorType.VALIDATION_FAILED
        CacToolErrorCode.CODING_SESSION_CONFIRMATION_DECLINED -> OperationErrorType.CANCELED_BY_POLICY
        CacToolErrorCode.CODING_DAEMON_ERROR, CacToolErrorCode.CODING_SESSION_PROVISIONING ->
            OperationErrorType.HTTP_5XX
    }

private fun cacRemoteErrorType(cause: CacRemoteException): OperationErrorType =
    when (cause) {
        is CacRemoteException.Unauthorized -> OperationErrorType.AUTH_UNAUTHENTICATED
        is CacRemoteException.NotConfigured, is CacRemoteException.SessionGone ->
            OperationErrorType.RESOURCE_NOT_FOUND
        is CacRemoteException.InvalidUrl -> OperationErrorType.VALIDATION_FAILED
        is CacRemoteException.Unreachable -> OperationErrorType.NETWORK_OFFLINE
        is CacRemoteException.TransportIo ->
            typedSignalOperationErrorType(cause.cause) ?: OperationErrorType.HTTP_5XX
        is CacRemoteException.NotMcpEndpoint -> OperationErrorType.HTTP_4XX
        is CacRemoteException.DaemonError -> OperationErrorType.HTTP_5XX
    }

private fun providedInferenceErrorType(cause: ProvidedInferenceException): OperationErrorType =
    when (cause) {
        is ProvidedInferenceException.StreamEndedUnexpectedly -> OperationErrorType.NETWORK_OFFLINE
        else ->
            OperationErrorType.fromHttpStatus(cause.httpStatus).takeIf { it != OperationErrorType.UNKNOWN }
                ?: OperationErrorType.HTTP_5XX
    }

private fun catalogFailureErrorType(errorCode: ApiModelCatalogErrorCode): OperationErrorType =
    when (errorCode) {
        ApiModelCatalogErrorCode.UNAUTHENTICATED,
        ApiModelCatalogErrorCode.INVALID_CREDENTIAL,
        -> OperationErrorType.AUTH_UNAUTHENTICATED
        ApiModelCatalogErrorCode.NOT_ENTITLED -> OperationErrorType.AUTH_NOT_ENTITLED
        ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR -> OperationErrorType.HTTP_4XX
        ApiModelCatalogErrorCode.RATE_LIMITED -> OperationErrorType.RATE_LIMITED
        ApiModelCatalogErrorCode.NETWORK_ERROR -> OperationErrorType.NETWORK_OFFLINE
        ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR,
        ApiModelCatalogErrorCode.UPSTREAM_ERROR,
        ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
        -> OperationErrorType.HTTP_5XX
        ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED -> OperationErrorType.RESOURCE_NOT_FOUND
        ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER -> OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED
    }
