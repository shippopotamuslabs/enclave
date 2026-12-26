package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

data class ApiModelCatalogResult(
    val models: List<DiscoveredApiModel>,
    val isTruncated: Boolean = false,
)

/** Closed transport-neutral vocabulary for failures raised by [ApiModelCatalogPort]. */
enum class ApiModelCatalogErrorCode(
    val wireCode: String,
) {
    UNAUTHENTICATED("unauthenticated"),
    NOT_ENTITLED("entitlement_required"),
    RATE_LIMITED("rate_limited"),
    CATALOG_NOT_CONFIGURED("catalog_not_configured"),
    UNSUPPORTED_PROVIDER("unsupported_provider"),
    INVALID_CREDENTIAL("invalid_credential"),
    NETWORK_ERROR("network_error"),
    MALFORMED_RESPONSE("malformed_response"),
    UPSTREAM_CLIENT_ERROR("upstream_error"),
    UPSTREAM_SERVER_ERROR("upstream_error"),
    UPSTREAM_ERROR("upstream_error"),
}

/** Typed failure raised by [ApiModelCatalogPort] implementations across network, auth, upstream, and parse errors. */
class ApiModelCatalogException(
    val errorCode: ApiModelCatalogErrorCode,
    override val message: String,
    val code: String = errorCode.wireCode,
    cause: Throwable? = null,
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
