package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.settings.SearchProvider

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
    val baseUrl: String? = null,
    val openaiApiMode: OpenAiApiMode? = null,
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
 * The single vault-proxy eligibility predicate (ENC-1159): the key lives
 * in the server vault AND the provider's chat can be driven through the
 * BYOK proxy today. Alias-plus-local-key rows are never eligible:
 * [isByokVaulted] is false for them (a device key blob is present), so
 * they keep resolving through the direct device-key path.
 */
val ApiCredentials.isByokVaultProxyEligible: Boolean
    get() = isByokVaulted && provider.supportsByokVaultProxyChat

/** Per-provider vault facts: the server vault id plus proxy-chat support. */
private data class ByokVaultProviderInfo(
    val serverId: String?,
    val supportsProxyChat: Boolean,
)

/**
 * The one provider table behind the vault derivations below. Anthropic
 * and Google joined the vault proxy with the unified inference gateway
 * (ENC-1504): the gateway's native adapters drive their wire formats
 * server-side, so every chat provider supports proxy chat. fal.ai is
 * media-only with no chat surface, but vaultable for media (ENC-1164
 * server matrix row `fal`), so its server id is enrolled while proxy
 * chat stays unsupported.
 */
private val BYOK_VAULT_PROVIDER_INFO: Map<ApiProvider, ByokVaultProviderInfo> =
    mapOf(
        ApiProvider.ANTHROPIC to ByokVaultProviderInfo(serverId = "anthropic", supportsProxyChat = true),
        ApiProvider.OPENAI to ByokVaultProviderInfo(serverId = "openai", supportsProxyChat = true),
        ApiProvider.OPENROUTER to ByokVaultProviderInfo(serverId = "openrouter", supportsProxyChat = true),
        ApiProvider.XAI to ByokVaultProviderInfo(serverId = "xai", supportsProxyChat = true),
        ApiProvider.GOOGLE to ByokVaultProviderInfo(serverId = "google", supportsProxyChat = true),
        ApiProvider.ZAI to ByokVaultProviderInfo(serverId = "zai", supportsProxyChat = true),
        ApiProvider.DEEPSEEK to ByokVaultProviderInfo(serverId = "deepseek", supportsProxyChat = true),
        ApiProvider.FAL to ByokVaultProviderInfo(serverId = "fal", supportsProxyChat = false),
        ApiProvider.PROVIDED to ByokVaultProviderInfo(serverId = null, supportsProxyChat = false),
    )

/**
 * Server vault provider id for enrollment/proxy allowlists, or null
 * when the provider cannot be vaulted at all.
 */
val ApiProvider.byokVaultProviderId: String?
    get() = BYOK_VAULT_PROVIDER_INFO[this]?.serverId

/** True when this provider's chat can be driven through the BYOK proxy today. */
val ApiProvider.supportsByokVaultProxyChat: Boolean
    get() = BYOK_VAULT_PROVIDER_INFO[this]?.supportsProxyChat ?: false

val ApiProvider.supportsByokCustomBaseUrl: Boolean
    get() = this == ApiProvider.OPENAI || this == ApiProvider.ANTHROPIC

val ApiProvider.supportsOpenAiApiMode: Boolean
    get() = this == ApiProvider.OPENAI

data class NormalizedVaultBaseUrl(
    val baseUrl: String?,
    val openaiApiMode: OpenAiApiMode?,
)

fun normalizeVaultBaseUrl(
    provider: ApiProvider,
    rawBaseUrl: String?,
    currentMode: OpenAiApiMode?,
): NormalizedVaultBaseUrl {
    var value = rawBaseUrl?.trim().orEmpty()
    while (value.endsWith("/") && !value.endsWith("://")) {
        value = value.dropLast(1)
    }
    var mode = currentMode
    if (provider.supportsOpenAiApiMode) {
        val lower = value.lowercase()
        val suffixMode =
            when {
                lower.endsWith("/chat/completions") -> OpenAiApiMode.CHAT_COMPLETIONS
                lower.endsWith("/responses") -> OpenAiApiMode.RESPONSES
                else -> null
            }
        if (suffixMode != null) {
            val suffixLength =
                if (suffixMode == OpenAiApiMode.CHAT_COMPLETIONS) {
                    "/chat/completions".length
                } else {
                    "/responses".length
                }
            value = value.dropLast(suffixLength).trimEnd('/')
            mode = suffixMode
        }
    }
    return NormalizedVaultBaseUrl(baseUrl = value.takeIf { it.isNotBlank() }, openaiApiMode = mode)
}

fun isValidOptionalHttpsBaseUrl(value: String?): Boolean {
    val trimmed = value?.trim().orEmpty()
    if (trimmed.isEmpty()) return true
    if (trimmed.any { it.isWhitespace() }) return false
    if (!trimmed.lowercase().startsWith("https://")) return false
    return trimmed.substring(8).substringBefore('/').isNotBlank()
}

/** The provider for a server vault id, or null when the id is not a vault provider. */
fun apiProviderForByokVaultServerId(serverId: String?): ApiProvider? =
    serverId?.let { id -> BYOK_VAULT_PROVIDER_INFO.entries.firstOrNull { it.value.serverId == id }?.key }

/**
 * ENC-1162: vaultable search providers. Server ids mirror the
 * functions `BYOK_SEARCH_PROVIDER_MATRIX` rows. `X` is the X
 * recent-search API (api.x.com), distinct from the `xai` chat provider.
 */
enum class ByokSearchVaultProvider(
    val serverId: String,
) {
    TAVILY("tavily"),
    EXA("exa"),
    X("xai-x"),
}

/** The vault search provider behind a web-search selection. */
val SearchProvider.byokVaultSearchProvider: ByokSearchVaultProvider
    get() =
        when (this) {
            SearchProvider.TAVILY -> ByokSearchVaultProvider.TAVILY
            SearchProvider.EXA -> ByokSearchVaultProvider.EXA
        }

/** The search vault provider for a server id, or null when it is not a search provider. */
fun byokSearchVaultProviderForServerId(serverId: String?): ByokSearchVaultProvider? =
    ByokSearchVaultProvider.entries.firstOrNull { it.serverId == serverId }

/**
 * Search vault eligibility (ENC-1162): a vault marker id is present.
 * Deliberately separate from [ApiCredentials.isByokVaultProxyEligible]:
 * search credentials are not `ApiCredentials` rows (they live behind the
 * search settings aliases) and their providers have no chat surface, so
 * the chat predicate over `ApiProvider` cannot gate them. A search alias
 * slot holds a marker XOR a device key, so a non-null id implies no
 * device key is present for that search provider.
 */
fun isByokVaultSearchEligible(vaultCredentialId: String?): Boolean = !vaultCredentialId.isNullOrBlank()

/**
 * The single presence derivation for an enrolled search credential
 * (ENC-568): presence is read from the stored alias value alone — a
 * `vaulted:<credentialId>` marker means the provider is enrolled and
 * present; anything else (absent, blank, or a legacy device-key value
 * from before enrollment) means not present. Settings storage derives
 * both its present flag and its vault credential id from this one
 * result, so no second presence write can drift from it.
 */
data class ByokSearchPresence(
    val vaultCredentialId: String?,
) {
    val isPresent: Boolean
        get() = vaultCredentialId != null
}

/** Derives [ByokSearchPresence] from one stored search alias value. */
fun byokSearchPresence(storedAliasValue: String?): ByokSearchPresence =
    ByokSearchPresence(ByokVaultCredentialMarker.vaultCredentialIdFromAlias(storedAliasValue.orEmpty()))

/**
 * Server vault provider id the speech relay requires for a BYOK STT
 * session (ENC-1166; relay `expectedVaultProvider("stt")` in
 * `relay/src/vault.ts`). A vaulted credential enrolled for any other
 * provider answers `credential_not_found` at the relay, so only a
 * row whose provider maps to this server id may thread its
 * credential id into a dictation session; every other row keeps the
 * metered Provided branch. No [ApiProvider] maps to `meta`
 * (ENC-1168 review: a META enum entry was dropped again — every
 * capability flag would be false and no picker can create a Meta row:
 * BYOK pickers filter on chat/media/realtime support and dictation
 * has no speech-asset credential picker), so this derivation is null
 * for every credential row the shipped pickers can create today. The
 * string id alone carries the server mapping until speech enrollment
 * exists. Fail-closed behavior is unchanged.
 */
const val BYOK_STT_VAULT_PROVIDER_ID = "meta"

/**
 * True when this credential is the vault-backed speech-to-text
 * credential: a vaulted row (marker alias, no device key) whose
 * provider is the relay's STT vault provider. Mirrors
 * [isByokVaultProxyEligible] for the speech lane.
 */
val ApiCredentials.isByokVaultSttEligible: Boolean
    get() = isByokVaulted && provider.byokVaultProviderId == BYOK_STT_VAULT_PROVIDER_ID

/**
 * The vault credential id to thread into a streaming STT session
 * (ENC-1166), or null for the Provided branch when no vaulted STT
 * credential exists. Reuses the `vaulted:<id>` marker parsing above;
 * no parallel credential store is introduced.
 */
fun sttVaultCredentialId(credentials: List<ApiCredentials>): String? =
    credentials.firstOrNull { it.isByokVaultSttEligible }?.byokVaultCredentialId
