package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DeepSeekEndpoint
import com.browntowndev.enclave.domain.model.inference.ZaiEndpoint
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/** ENC-1168: the one shared code for a legacy on-device credential row, named by both taxonomies. */
const val LEGACY_DEVICE_CREDENTIAL_CODE = "legacy_device_credential"

/** Bounded blocked-save reason codes (ENC-1168): typed codes mirroring [OperationErrorType]. */
enum class VaultBlockedReason(
    val code: String,
    val errorType: OperationErrorType,
) {
    AUTH_UNAUTHENTICATED("auth_unauthenticated", OperationErrorType.AUTH_UNAUTHENTICATED),
    PROVIDER_UNSUPPORTED("byok_vault_provider_unsupported", OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED),
    DEVICE_KEY_RETIRED("device_key_retired", OperationErrorType.UNKNOWN),
    CUSTOM_BASE_URL_UNSUPPORTED("custom_base_url_unsupported", OperationErrorType.VALIDATION_FAILED),
}

/** ENC-1168: bounded row-shape codes (separate from reason codes even where equal), typed (round 5). */
enum class VaultRowShape(
    val code: String,
) {
    VAULTED_CREDENTIAL("vaulted_credential"),
    LEGACY_DEVICE_CREDENTIAL(LEGACY_DEVICE_CREDENTIAL_CODE),
    NEW_CREDENTIAL("new_credential"),
}

/**
 * One blocked-save branch (ENC-1168): snackbar copy plus the blocked
 * reason, the provider, and the row shape; the telemetry error type
 * derives from the reason alone.
 */
data class BlockedSaveReason(
    val message: String,
    val reasonCode: VaultBlockedReason,
    val provider: ApiProvider,
    val rowShape: VaultRowShape,
) {
    val errorType: OperationErrorType
        get() = reasonCode.errorType
}

/**
 * ENC-1165: vault enrollment is the only credential save path for
 * proxy-chat providers (no toggle, no device-key save). Derived
 * from the code-only gate [vaultBlockedReasonCode]: true exactly
 * when no blocked branch applies (signed in and a
 * proxy-chat-capable provider; new, vaulted, and legacy rows all
 * enroll, ENC-1172), without building a
 * [BlockedSaveReason]. ENC-1496: a custom base URL also blocks
 * enrollment (the vault proxy drives canonical endpoints only),
 * so enrollment applies only for a blank or known base URL. The
 * base-URL field stays editable; a custom URL is refused visibly
 * at save instead of being silently dropped.
 */
fun byokVaultEnrollmentApplies(
    isSignedIn: Boolean,
    provider: ApiProvider,
    baseUrl: String? = null,
): Boolean =
    vaultBlockedReasonCode(
        isSignedIn = isSignedIn,
        provider = provider,
        baseUrl = baseUrl,
    ) == null

/**
 * True when [baseUrl] is a custom (non-canonical) endpoint for
 * [provider] (ENC-1496): non-blank and not one of the provider's
 * known endpoints. Providers with a closed endpoint set (ZAI,
 * DEEPSEEK) know their preset URLs, so a preset pick is never
 * custom; providers with no default base URL (OPENAI) treat any
 * non-blank URL as custom.
 */
fun hasCustomBaseUrl(
    provider: ApiProvider,
    baseUrl: String?,
): Boolean {
    val normalized = baseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return false
    val known =
        when (provider) {
            ApiProvider.ZAI -> setOf(ZaiEndpoint.PUBLIC.baseUrl, ZaiEndpoint.CODING.baseUrl)
            ApiProvider.DEEPSEEK -> setOf(DeepSeekEndpoint.OFFICIAL.baseUrl)
            else -> setOfNotNull(provider.defaultBaseUrl()?.trimEnd('/'))
        }
    return known.none { it.equals(normalized, ignoreCase = true) }
}

/**
 * Code-only gate for a typed-key save (ENC-1168): the blocked branch
 * code in gate order (signed out, unsupported provider), or null
 * when the save is in scope for vault enrollment. A typed key over
 * a legacy device-key row is in scope (ENC-1172): it enrolls and
 * migrates the row inline instead of asking for delete-and-re-add.
 * This function is the single owner of the gate conditions and
 * constructs no [BlockedSaveReason]: the coordinator gate builds
 * one from the returned code at save time, and
 * [byokVaultEnrollmentApplies] derives from the null check alone.
 */
fun vaultBlockedReasonCode(
    isSignedIn: Boolean,
    provider: ApiProvider,
    baseUrl: String? = null,
): VaultBlockedReason? =
    when {
        !isSignedIn -> VaultBlockedReason.AUTH_UNAUTHENTICATED
        !provider.supportsByokVaultProxyChat -> VaultBlockedReason.PROVIDER_UNSUPPORTED
        // ENC-1496: reached only for proxy-chat providers. A custom
        // base URL cannot enroll: the proxy drives canonical
        // endpoints only, so the save refuses visibly (see
        // [blockedSaveReason]) instead of silently dropping it.
        hasCustomBaseUrl(provider, baseUrl) -> VaultBlockedReason.CUSTOM_BASE_URL_UNSUPPORTED
        else -> null
    }

/**
 * Builds the blocked branch (snackbar copy plus telemetry codes) for
 * a [code] from [vaultBlockedReasonCode] (or the salvage code), at
 * save time, carrying the [provider] and [rowShape] derived from
 * the draft by the caller.
 */
fun blockedSaveReason(
    code: VaultBlockedReason,
    provider: ApiProvider,
    rowShape: VaultRowShape,
): BlockedSaveReason {
    val message =
        when (code) {
            VaultBlockedReason.AUTH_UNAUTHENTICATED ->
                "Sign in to store your provider key in your vault."
            VaultBlockedReason.PROVIDER_UNSUPPORTED ->
                "${provider.displayName} cloud chat is not available through Enclave functions yet."
            VaultBlockedReason.DEVICE_KEY_RETIRED ->
                "Keys stored on this device can no longer be used. Store the key in your vault instead."
            VaultBlockedReason.CUSTOM_BASE_URL_UNSUPPORTED ->
                "Custom base URLs aren't supported for vault-stored ${provider.displayName} credentials. " +
                    "Clear the Base URL field to store the key in your vault."
        }
    return BlockedSaveReason(
        message = message,
        reasonCode = code,
        provider = provider,
        rowShape = rowShape,
    )
}

/**
 * Salvage blocked branch (ENC-1168): the blank-key salvage path only
 * reaches its two sub-branches (signed out → auth, signed in →
 * device-key-retired); code selection stays here and delegates to
 * [blockedSaveReason].
 */
fun salvageBlockedReason(
    isSignedIn: Boolean,
    provider: ApiProvider,
    rowShape: VaultRowShape,
): BlockedSaveReason =
    blockedSaveReason(
        code =
            if (!isSignedIn) {
                VaultBlockedReason.AUTH_UNAUTHENTICATED
            } else {
                VaultBlockedReason.DEVICE_KEY_RETIRED
            },
        provider = provider,
        rowShape = rowShape,
    )

/**
 * Row shape code for blocked-save outcomes (ENC-1168 amendment): the
 * shape of the stored row the save was attempted over, derived from
 * the draft only. Fixed codes, never credential id values.
 * [isVaulted] comes from the raw `vaulted:<id>` draft alias marker:
 * the mapper clears `byokVaultCredentialId` for non-proxy providers.
 */
fun vaultSaveRowShapeCode(
    existingCredentialsId: String?,
    isVaulted: Boolean,
): VaultRowShape =
    when {
        isVaulted -> VaultRowShape.VAULTED_CREDENTIAL
        existingCredentialsId != null -> VaultRowShape.LEGACY_DEVICE_CREDENTIAL
        else -> VaultRowShape.NEW_CREDENTIAL
    }
