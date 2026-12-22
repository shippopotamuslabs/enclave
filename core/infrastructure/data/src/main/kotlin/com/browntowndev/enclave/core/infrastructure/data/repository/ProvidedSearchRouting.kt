package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ModelSource
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * ENC-1156 routing rule for search tools: route through the Provided
 * proxy only when the active assignment for [modelType] is
 * [ModelSource.PROVIDED], no BYOK credential is configured for the
 * search provider, and a proxy call can be attempted at all (the
 * [ProvidedSearchRepository.isAvailable] signed-in gate). Any other
 * combination keeps the existing direct BYOK/local path unchanged;
 * signed-out users never reach the proxy.
 */
internal suspend fun shouldUseProvidedSearch(
    defaultModelPort: DefaultModelPort?,
    modelType: ModelType,
    byokKeyPresent: Boolean,
    providedSearchRepository: ProvidedSearchRepository?,
): Boolean {
    if (providedSearchRepository == null || byokKeyPresent) return false
    if (defaultModelPort?.getDefault(modelType)?.source != ModelSource.PROVIDED) return false
    return providedSearchRepository.isAvailable()
}

/** Distinct tool-error JSON for a proxy failure, by error code. */
internal fun providedProxyErrorJson(error: ProvidedSearchProxyException): String =
    buildJsonObject {
        put("success", false)
        put("error", error.code)
        put("message", error.message ?: error.code)
    }.toString()
