package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * ENC-557/Chomp: the single non-key-derived credential identity used by
 * `findMatchingCredentials` everywhere (repository and fakes alike).
 * Effective base URL is the trimmed input, or the provider default when
 * the input is blank; a provider with no default keeps `null` as `null`
 * (never coerced to an empty string), so two nulls match and a real URL
 * never matches a missing one.
 */
fun effectiveCredentialBaseUrl(
    provider: ApiProvider,
    baseUrl: String?,
): String? =
    baseUrl
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: provider
            .defaultBaseUrl()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

/**
 * A resolved lookup identity: [alias] is the one identity alias a caller
 * resolved before calling (for enrolled marker rows it encodes the vault
 * credential id). A blank or null alias resolves to no identity.
 */
data class CredentialIdentity(
    val provider: ApiProvider,
    val effectiveBaseUrl: String?,
    val alias: String,
)

/** Builds the identity for one lookup, or null when [alias] is blank/null. */
fun credentialIdentity(
    provider: ApiProvider,
    baseUrl: String?,
    alias: String?,
): CredentialIdentity? {
    val normalizedAlias = alias?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return CredentialIdentity(
        provider = provider,
        effectiveBaseUrl = effectiveCredentialBaseUrl(provider, baseUrl),
        alias = normalizedAlias,
    )
}

/** True when this credential carries exactly the [identity] provider, alias, and effective base URL. */
fun ApiCredentials.matchesIdentity(identity: CredentialIdentity): Boolean =
    provider == identity.provider &&
        credentialAlias == identity.alias &&
        effectiveCredentialBaseUrl(provider, baseUrl) == identity.effectiveBaseUrl
