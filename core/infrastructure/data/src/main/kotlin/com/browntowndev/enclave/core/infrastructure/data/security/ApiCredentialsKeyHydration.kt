package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.decryptLegacyFallback
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity

internal fun decryptApiCredentialsKey(
    entity: ApiCredentialsEntity,
    cryptoManager: CryptoManagerPort,
): String? {
    if (entity.deleted) return null
    val encryptedKey = entity.encryptedApiKey ?: return null
    if (!cryptoManager.isDeviceKeyAvailable()) return null
    return cryptoManager
        .decryptLegacyFallback(
            encryptedKey,
            AadContext("ApiCredentialsEntity", "encryptedApiKey", entity.id.value).toBytes(),
        ).getOrNull()
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}
