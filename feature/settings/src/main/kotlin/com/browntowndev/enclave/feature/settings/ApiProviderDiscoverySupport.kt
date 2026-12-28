// ENC-1171 (TooManyFunctions, 13 functions): discovery helpers are one cohesive surface; grouping rejected: extracting would scatter the fetch/discovery-failure pair callers reach through fetchDiscoveredApiModels.
@file:Suppress("TooManyFunctions")

package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.normalizeFromDiscoveredModels
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Reusable credential wins over the draft's own alias; blank aliases never
 * resolve. Shared by the generic transient state and the BYOK coordinator.
 */

internal fun resolveReusableCredentialAlias(
    selectedReusableAlias: String?,
    assetCredentialAlias: String,
): String? = selectedReusableAlias?.takeIf { it.isNotBlank() } ?: assetCredentialAlias.takeIf { it.isNotBlank() }

/** Source alias for a save: the selected reusable credential only when no fresh key was typed. */
internal fun saveSourceCredentialAlias(
    selectedReusableAlias: String?,
    currentApiKey: String,
): String? = if (currentApiKey.isBlank()) selectedReusableAlias else null

/** Bounded model-discovery failure detail (ENC-1171): `model_discovery_failed;provider=<code>`. */
internal fun modelDiscoveryFailedErrorMessage(provider: ApiProvider): String =
    "model_discovery_failed;provider=${provider.telemetryCode()}"

/**
 * Discovery error type: catalog failures map by code; provided-inference failures keep their HTTP mapping.
 * Never UNKNOWN: discovery has no generic bucket, so unmappable causes fall back to a concrete
 * type (blank-credential validation, stream EOF as offline, everything else as upstream 5xx).
 */
internal fun discoveryFailureErrorType(cause: Throwable): OperationErrorType =
    when (cause) {
        is ApiModelCatalogException -> catalogFailureErrorType(cause.errorCode)
        is ProvidedInferenceException.StreamEndedUnexpectedly -> OperationErrorType.NETWORK_OFFLINE
        is ProvidedInferenceException ->
            OperationErrorType.fromHttpStatus(cause.httpStatus).takeIf { it != OperationErrorType.UNKNOWN }
                ?: OperationErrorType.HTTP_5XX
        is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
        else -> OperationErrorType.HTTP_5XX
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

/**
 * Settings failure error type (ENC-1184): provider/catalog causes keep the discovery
 * mapping; typed local signals map directly; everything else falls back to the concrete
 * HTTP_5XX bucket (same no-generic-bucket rule as discovery) so no in-scope site emits UNKNOWN.
 */
internal fun settingsFailureErrorType(cause: Throwable): OperationErrorType =
    when (cause) {
        is ApiModelCatalogException, is ProvidedInferenceException -> discoveryFailureErrorType(cause)
        is SocketTimeoutException -> OperationErrorType.NETWORK_TIMEOUT
        is UnknownHostException, is ConnectException, is SocketException -> OperationErrorType.NETWORK_OFFLINE
        is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
        is SecurityException -> OperationErrorType.AUTH_UNAUTHENTICATED
        is FileNotFoundException, is NoSuchElementException -> OperationErrorType.RESOURCE_NOT_FOUND
        is IOException ->
            if ("No space left" in (cause.message ?: "")) OperationErrorType.INSUFFICIENT_STORAGE else OperationErrorType.HTTP_5XX
        else -> OperationErrorType.HTTP_5XX
    }

/** Shared discovery failure handling (ENC-1171): expected failure with the bounded discovery detail. */
internal fun ViewModelErrorHandler.handleModelDiscoveryFailure(
    operationName: String,
    userMessage: String,
    cause: Throwable,
    provider: ApiProvider?,
) {
    handleExpected(
        operationName = operationName,
        userMessage = userMessage,
        cause = cause,
        errorType = discoveryFailureErrorType(cause),
        devMessage = provider?.let(::modelDiscoveryFailedErrorMessage) ?: "model_discovery_failed",
    )
}

/** Single discovery fetch shared by the generic lifecycle and BYOK fetch paths. */
internal suspend fun fetchDiscoveredApiModels(
    apiProviderUseCases: SettingsApiProviderUseCases,
    request: ApiModelDiscoveryRequest,
): ApiModelDiscoveryResult = apiProviderUseCases.discoverApiModels(request)

internal fun resolveApiCredentialAlias(
    state: ApiProvidersTransientState,
    asset: ApiModelAssetUi,
): String? = resolveReusableCredentialAlias(state.selectedReusableApiCredentialAlias, asset.credentialAlias)

internal fun ApiProvidersTransientState.discoveredModelFor(preset: ApiModelConfigUi?): DiscoveredApiModel? =
    discoveredApiModels.find { it.id == preset?.modelId }

internal fun ApiProvidersTransientState.normalizeVisionCapability(
    preset: ApiModelConfigUi?,
    models: List<DiscoveredApiModel> = discoveredApiModels,
): ApiModelConfigUi? = normalizePresetFromDiscovery(preset, models)

internal fun ApiProvidersTransientState.normalizePresetFromDiscovery(
    preset: ApiModelConfigUi?,
    models: List<DiscoveredApiModel> = discoveredApiModels,
): ApiModelConfigUi? = preset?.normalizeFromDiscoveredModels(models.map { it.toUi() })

internal fun ApiModelAssetUi?.matchesDiscoveryScope(other: ApiModelAssetUi?): Boolean {
    if (this == null || other == null) return false
    if (provider != other.provider) return false
    if (baseUrl.normalizedDiscoveryBaseUrl() != other.baseUrl.normalizedDiscoveryBaseUrl()) return false
    val currentAlias = credentialAlias.takeIf(String::isNotBlank)
    val nextAlias = other.credentialAlias.takeIf(String::isNotBlank)
    return currentAlias == null || nextAlias == null || currentAlias == nextAlias
}

internal fun String?.normalizedDiscoveryBaseUrl(): String = this?.trim().orEmpty()

internal fun List<DiscoveredApiModel>.mergeSelectedModel(preset: ApiModelConfigUi?): List<DiscoveredApiModel> =
    when {
        preset == null || preset.modelId.isBlank() -> this
        any { it.id == preset.modelId } -> this
        else -> listOf(DiscoveredApiModel(id = preset.modelId)) + this
    }
