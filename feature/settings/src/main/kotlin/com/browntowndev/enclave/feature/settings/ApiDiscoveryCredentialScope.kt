package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain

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

internal fun resolveApiCredentialAlias(
    state: ApiProvidersTransientState,
    asset: ApiModelAssetUi,
): String? = resolveReusableCredentialAlias(state.selectedReusableApiCredentialAlias, asset.credentialAlias)

internal fun String?.normalizedDiscoveryBaseUrl(): String = this?.trim().orEmpty()

internal fun ApiModelAssetUi?.matchesDiscoveryScope(other: ApiModelAssetUi?): Boolean {
    if (this == null || other == null) return false
    if (provider != other.provider) return false
    if (baseUrl.normalizedDiscoveryBaseUrl() != other.baseUrl.normalizedDiscoveryBaseUrl()) return false
    val currentAlias = credentialAlias.takeIf(String::isNotBlank)
    val nextAlias = other.credentialAlias.takeIf(String::isNotBlank)
    return currentAlias == null || nextAlias == null || currentAlias == nextAlias
}

internal fun ApiModelAssetUi.toDiscoveryScope(): ApiModelDiscoveryScope =
    ApiModelDiscoveryScope(
        provider = provider.toDomain(),
        baseUrl = baseUrl.normalizedDiscoveryBaseUrl(),
        credentialAlias = credentialAlias.takeIf(String::isNotBlank),
    )

internal fun apiConnectionFingerprint(
    provider: com.browntowndev.enclave.domain.model.inference.ApiProvider,
    baseUrl: String?,
    openaiApiMode: String,
    apiKey: String,
    credentialAlias: String?,
): String =
    "${provider.name}|${baseUrl.normalizedDiscoveryBaseUrl()}|$openaiApiMode|" +
        "${apiKey.ifBlank { credentialAlias.orEmpty() }}"
