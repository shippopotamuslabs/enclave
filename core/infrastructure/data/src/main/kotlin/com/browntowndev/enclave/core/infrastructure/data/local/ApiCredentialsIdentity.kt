package com.browntowndev.enclave.core.infrastructure.data.local

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Canonical identity input shared by the legacy digest and the slice D HMAC form. */
internal fun buildApiCredentialsIdentityInput(
    provider: String,
    baseUrl: String?,
    apiKey: String,
): String {
    val normalizedBaseUrl = baseUrl.normalizedBaseUrl()
    return buildString {
        append(provider.trim())
        append('|')
        append(normalizedBaseUrl)
        append('|')
        append(apiKey)
    }
}

/**
 * Legacy unsalted SHA-256 identity signature. ENC-356 slice D keeps this ONLY as a read-side
 * fallback for matching rows and Firestore documents written before the upgrade; new stored
 * signatures are always the DEK-keyed HMAC form from [buildApiCredentialsIdentityHmacSignature].
 */
internal fun buildApiCredentialsIdentitySignature(
    provider: String,
    baseUrl: String?,
    apiKey: String,
): String {
    val input = buildApiCredentialsIdentityInput(provider, baseUrl, apiKey)
    val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
    return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
}

internal fun buildApiCredentialsIdentitySignature(
    provider: ApiProvider,
    baseUrl: String?,
    apiKey: String,
): String =
    buildApiCredentialsIdentitySignature(
        provider = provider.name,
        baseUrl = baseUrl,
        apiKey = apiKey,
    )

/**
 * ENC-356 slice D signature: `hmacv1:` + hex(HMAC-SHA256(DEK, provider|normalizedBaseUrl|apiKey)).
 * Keyed by the vault DEK, so a leaked Firestore document no longer lets an attacker test
 * candidate keys offline. The prefix distinguishes the form from a legacy 64-hex SHA-256
 * value inside the same existing column and unique index.
 */
internal fun buildApiCredentialsIdentityHmacSignature(
    provider: String,
    baseUrl: String?,
    apiKey: String,
    dek: ByteArray,
): String {
    val input = buildApiCredentialsIdentityInput(provider, baseUrl, apiKey)
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(dek, "HmacSHA256"))
    val digest = mac.doFinal(input.toByteArray(Charsets.UTF_8))
    return HMAC_SIGNATURE_PREFIX + digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
}

internal fun buildApiCredentialsIdentityHmacSignature(
    provider: ApiProvider,
    baseUrl: String?,
    apiKey: String,
    dek: ByteArray,
): String =
    buildApiCredentialsIdentityHmacSignature(
        provider = provider.name,
        baseUrl = baseUrl,
        apiKey = apiKey,
        dek = dek,
    )

internal fun isLegacyApiCredentialsSignature(signature: String?): Boolean =
    signature != null && signature.isNotBlank() && !signature.startsWith(HMAC_SIGNATURE_PREFIX)

internal fun isHmacApiCredentialsSignature(signature: String?): Boolean =
    signature != null && signature.startsWith(HMAC_SIGNATURE_PREFIX)

internal const val HMAC_SIGNATURE_PREFIX = "hmacv1:"

internal fun String?.normalizedBaseUrl(): String = this?.trim().orEmpty()
