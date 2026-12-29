// ENC-1171 (TooManyFunctions, 13 functions): discovery helpers are one cohesive surface; grouping rejected: extracting would scatter the fetch/discovery-failure pair callers reach through fetchDiscoveredApiModels.
@file:Suppress("TooManyFunctions")

package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.normalizeFromDiscoveredModels
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryFailureErrorType
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import java.util.Locale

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

/** Bounded telemetry segment for a provider: the lowercased enum name. */
internal fun ApiProvider.telemetryCode(): String = name.lowercase(Locale.ROOT)

/** Bounded model-discovery failure detail (ENC-1171): `model_discovery_failed;provider=<code>`. */
internal fun modelDiscoveryFailedErrorMessage(provider: ApiProvider): String =
    "model_discovery_failed;provider=${provider.telemetryCode()}"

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
