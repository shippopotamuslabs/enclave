package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * Metadata for a BYOK credential held server-side in the Enclave vault
 * (ENC-1159): the provider key itself lives only in the KMS-envelope
 * vault; the device keeps this metadata plus a local [ApiCredentials]
 * row whose key blob stays null. No key material ever appears here.
 */
data class ByokVaultCredential(
    val id: String,
    val provider: ApiProvider,
    val label: String,
    val createdAtMs: Long,
)

/**
 * Vault marker encoding: a vaulted local credential row carries the
 * credential alias `vaulted:<vaultCredentialId>` and a null encrypted
 * key, so it round-trips through the existing credential table and sync
 * with no schema change and no key material on device.
 */
object ByokVaultCredentialMarker {
    const val ALIAS_PREFIX = "vaulted:"

    fun aliasFor(vaultCredentialId: String): String = ALIAS_PREFIX + vaultCredentialId

    fun vaultCredentialIdFromAlias(credentialAlias: String): String? =
        credentialAlias
            .takeIf { it.startsWith(ALIAS_PREFIX) }
            ?.removePrefix(ALIAS_PREFIX)
            ?.takeIf { it.isNotBlank() }
}

/** The server vault id when this credential is vault-backed, else null. */
val ApiCredentials.byokVaultCredentialId: String?
    get() = ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentialAlias)

/** True when this credential's key lives in the server vault, not on device. */
val ApiCredentials.isByokVaulted: Boolean
    get() = byokVaultCredentialId != null && encryptedApiKey == null

/**
 * Server vault provider id for the proxy allowlist, or null when the
 * provider cannot be vaulted (fal.ai is media-only with no chat surface).
 */
val ApiProvider.byokVaultProviderId: String?
    get() =
        when (this) {
            ApiProvider.ANTHROPIC -> "anthropic"
            ApiProvider.OPENAI -> "openai"
            ApiProvider.OPENROUTER -> "openrouter"
            ApiProvider.XAI -> "xai"
            ApiProvider.GOOGLE -> "google"
            ApiProvider.ZAI -> "zai"
            ApiProvider.DEEPSEEK -> "deepseek"
            ApiProvider.FAL, ApiProvider.PROVIDED -> null
        }

/**
 * Providers whose chat wire format is OpenAI Chat Completions, so the
 * device-side BYOK proxy client can drive them today. Anthropic and
 * Google speak native wire formats; their vaulted chat routing joins
 * when a native-format proxy client lands (the server allowlist already
 * accepts their paths).
 */
val ApiProvider.supportsByokVaultProxyChat: Boolean
    get() =
        when (this) {
            ApiProvider.OPENAI,
            ApiProvider.OPENROUTER,
            ApiProvider.XAI,
            ApiProvider.ZAI,
            ApiProvider.DEEPSEEK,
            -> true
            ApiProvider.ANTHROPIC, ApiProvider.GOOGLE, ApiProvider.FAL, ApiProvider.PROVIDED -> false
        }
