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
        // MediaToolExecutor bounded soft-failure codes (ENC-1230).
        MEDIA_CODE_MISSING_API_KEY -> OperationErrorType.AUTH_UNAUTHENTICATED
        MEDIA_CODE_INVALID_MODEL -> OperationErrorType.VALIDATION_FAILED
        MEDIA_CODE_MODEL_NOT_CONFIGURED -> OperationErrorType.RESOURCE_NOT_FOUND
        MEDIA_CODE_PROVIDER_ERROR -> OperationErrorType.HTTP_5XX
        MEDIA_CODE_INVALID_REQUEST -> OperationErrorType.VALIDATION_FAILED
        else -> providedSearchProxyErrorType(code)
    }
}

internal const val MEDIA_CODE_MISSING_API_KEY = "missing_api_key"
internal const val MEDIA_CODE_INVALID_MODEL = "invalid_model"
internal const val MEDIA_CODE_MODEL_NOT_CONFIGURED = "model_not_configured"
internal const val MEDIA_CODE_PROVIDER_ERROR = "provider_error"
internal const val MEDIA_CODE_INVALID_REQUEST = "invalid_request"

/**
 * Bounded soft-failure code for a media generation failure (ENC-1230):
 * stable markers from Enclave's own media paths classify the kind, and
 * everything else falls to the provider-error bucket. The code rides
 * telemetry only; the user-facing error JSON keeps the original message.
 */
private val MEDIA_MISSING_API_KEY_MARKERS =
    listOf("(unauthenticated)", "(key_not_provisioned)", "requires sign-in", "API key")

private val MEDIA_NOT_CONFIGURED_MARKERS =
    listOf(
        "(not_configured)",
        "not configured",
        "model selected",
        "provider assigned",
        "model assigned",
        "provider not found",
    )

internal fun mediaSoftFailureCode(error: Throwable): String {
    val message = error.message.orEmpty()
    return when {
        error is IOException -> "Network error: $message"
        "does not support" in message -> MEDIA_CODE_INVALID_MODEL
        error is SecurityException || MEDIA_MISSING_API_KEY_MARKERS.any { it in message } ->
            MEDIA_CODE_MISSING_API_KEY
        "(invalid_request)" in message || error is IllegalArgumentException ->
            MEDIA_CODE_INVALID_REQUEST
        MEDIA_NOT_CONFIGURED_MARKERS.any { it in message } -> MEDIA_CODE_MODEL_NOT_CONFIGURED
        else -> MEDIA_CODE_PROVIDER_ERROR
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
