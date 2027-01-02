package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.config.normalizeVaultBaseUrl
import com.browntowndev.enclave.domain.model.config.supportsByokCustomBaseUrl
import com.browntowndev.enclave.domain.model.config.supportsOpenAiApiMode
import com.browntowndev.enclave.domain.model.inference.ApiProvider

internal data class EffectiveVaultRouting(
    val baseUrl: String?,
    val openaiApiMode: OpenAiApiMode?,
)

internal fun effectiveVaultRouting(
    provider: ApiProvider,
    baseUrl: String?,
    openaiApiMode: OpenAiApiMode?,
): EffectiveVaultRouting {
    val normalized = normalizeVaultBaseUrl(provider, baseUrl, openaiApiMode)
    return EffectiveVaultRouting(
        baseUrl = normalized.baseUrl.takeIf { provider.supportsByokCustomBaseUrl },
        openaiApiMode = normalized.openaiApiMode.takeIf { provider.supportsOpenAiApiMode },
    )
}

internal fun persistedVaultBaseUrl(
    provider: ApiProvider,
    metadataBaseUrl: String?,
    routing: EffectiveVaultRouting,
    unsupportedFallback: String?,
): String? =
    if (provider.supportsByokCustomBaseUrl) {
        metadataBaseUrl ?: routing.baseUrl
    } else {
        unsupportedFallback
    }

internal fun persistedVaultMode(
    provider: ApiProvider,
    metadataMode: OpenAiApiMode?,
    routing: EffectiveVaultRouting,
    unsupportedFallback: OpenAiApiMode?,
): OpenAiApiMode? =
    if (provider.supportsOpenAiApiMode) {
        metadataMode ?: routing.openaiApiMode
    } else {
        unsupportedFallback
    }
