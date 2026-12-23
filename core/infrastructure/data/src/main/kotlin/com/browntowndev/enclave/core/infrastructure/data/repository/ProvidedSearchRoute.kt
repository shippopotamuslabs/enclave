package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.domain.model.config.isByokVaultSearchEligible
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * ENC-1162 search routing, in precedence order:
 *
 * 1. [ProvidedSearchRoute.ProxyByok] — the resolved search credential is
 *    vaulted (marker alias, no device key) and a proxy call can be
 *    attempted (signed in). The client just calls the Provided function
 *    with `credentialId`; the server decides the key source.
 * 2. [ProvidedSearchRoute.Direct] — a device key is present (legacy
 *    search settings rows, removed in ENC-1165): today's direct BYOK
 *    client calls, unchanged.
 * 3. [ProvidedSearchRoute.ProxyProvided] — no device key, the active
 *    assignment for [ModelType] is [ModelSource.PROVIDED], and the user
 *    is signed in: today's metered Provided proxy flow, unchanged.
 * 4. Otherwise [ProvidedSearchRoute.Direct]; signed-out users never
 *    reach the proxy.
 */
internal enum class ProvidedSearchRoute {
    Direct,
    ProxyProvided,
    ProxyByok,
}

internal suspend fun resolveProvidedSearchRoute(
    defaultModelPort: DefaultModelPort?,
    modelType: ModelType,
    byokKeyPresent: Boolean,
    vaultCredentialId: String?,
    providedSearchRepository: ProvidedSearchRepository?,
): ProvidedSearchRoute {
    if (providedSearchRepository == null) return ProvidedSearchRoute.Direct
    if (isByokVaultSearchEligible(vaultCredentialId)) {
        return if (providedSearchRepository.isAvailable()) {
            ProvidedSearchRoute.ProxyByok
        } else {
            ProvidedSearchRoute.Direct
        }
    }
    if (byokKeyPresent) return ProvidedSearchRoute.Direct
    if (defaultModelPort?.getDefault(modelType)?.source != ModelSource.PROVIDED) {
        return ProvidedSearchRoute.Direct
    }
    return if (providedSearchRepository.isAvailable()) {
        ProvidedSearchRoute.ProxyProvided
    } else {
        ProvidedSearchRoute.Direct
    }
}

/** The envelope credential id for the proxy BYOK branch, else null (Provided branch). */
internal fun ProvidedSearchRoute.byokCredentialId(vaultCredentialId: String?): String? =
    if (this == ProvidedSearchRoute.ProxyByok) vaultCredentialId else null

/** Whether a BYOK key for the configured search provider is present. */
internal fun SettingsData.byokKeyPresent(): Boolean =
    when (searchProvider) {
        SearchProvider.TAVILY -> tavilyKeyPresent
        SearchProvider.EXA -> exaKeyPresent
    }

/** The vault credential id for the configured search provider, if any. */
internal fun SettingsData.vaultCredentialId(): String? =
    when (searchProvider) {
        SearchProvider.TAVILY -> tavilyVaultCredentialId
        SearchProvider.EXA -> exaVaultCredentialId
    }

/** Distinct tool-error JSON for a proxy failure, by error code. */
internal fun providedProxyErrorJson(error: ProvidedSearchProxyException): String =
    buildJsonObject {
        put("success", false)
        put("error", error.code)
        put("message", error.message ?: error.code)
    }.toString()
