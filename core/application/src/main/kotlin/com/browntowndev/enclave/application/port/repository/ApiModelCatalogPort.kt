package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

data class ApiModelCatalogResult(
    val models: List<DiscoveredApiModel>,
    val isTruncated: Boolean = false,
)

/** Closed transport-neutral vocabulary for failures raised by [ApiModelCatalogPort]. */
enum class ApiModelCatalogErrorCode {
    UNAUTHENTICATED,
    NOT_ENTITLED,
    RATE_LIMITED,
    CATALOG_NOT_CONFIGURED,
    UNSUPPORTED_PROVIDER,
    INVALID_CREDENTIAL,
    NETWORK_ERROR,
    MALFORMED_RESPONSE,
    UPSTREAM_CLIENT_ERROR,
    UPSTREAM_SERVER_ERROR,
    UPSTREAM_ERROR,
}

/** Typed failure raised by [ApiModelCatalogPort] implementations across network, auth, upstream, and parse errors. */
class ApiModelCatalogException(
    val errorCode: ApiModelCatalogErrorCode,
    override val message: String,
    cause: Throwable? = null,
    /** Server `Retry-After` delay in milliseconds (ENC-1328); null when absent or unparsable. */
    val retryAfterMs: Long? = null,
) : RuntimeException(message, cause)

/**
 * Live BYOK model discovery: [credential] is either a just-typed
 * key, a vault marker alias (`vaulted:<credentialId>`), or blank when a
 * server-held secret serves the catalog.
 */
interface ApiModelCatalogPort {
    suspend fun fetchModels(
        provider: ApiProvider,
        credential: String,
        baseUrl: String? = null,
    ): ApiModelCatalogResult

    suspend fun fetchModel(
        provider: ApiProvider,
        credential: String,
        modelId: String,
        baseUrl: String? = null,
    ): DiscoveredApiModel?

    /**
     * Fetches one bounded metadata-only page from the Fal catalog (ENC-1328):
     * omit [query] for trending browse (`sort=relevant`), pass [query] for
     * server-side search, and narrow with [category] / [status] as needed.
     * Never paginates; OpenAPI schema expansion happens only in [fetchModel].
     */
    suspend fun fetchFalCatalogPage(
        credential: String,
        category: String? = null,
        query: String? = null,
        status: String = "active",
    ): ApiModelCatalogResult =
        fetchModels(provider = ApiProvider.FAL, credential = credential)
}

/** Returns a just-typed key, a valid vaulted credential marker, or blank for non-vault aliases. */
fun resolveCatalogCredential(
    currentApiKey: String,
    credentialAlias: String?,
): String {
    if (currentApiKey.isNotBlank()) return currentApiKey
    val trimmedAlias = credentialAlias?.trim().orEmpty()
    if (trimmedAlias.startsWith(ByokVaultCredentialMarker.ALIAS_PREFIX)) {
        if (ByokVaultCredentialMarker.vaultCredentialIdFromAlias(trimmedAlias) == null) {
            throw ApiModelCatalogException(
                errorCode = ApiModelCatalogErrorCode.INVALID_CREDENTIAL,
                message = "Malformed vaulted credential alias.",
            )
        }
        return trimmedAlias
    }
    return ""
}
