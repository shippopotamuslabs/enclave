package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity

internal fun decryptApiCredentialsKey(
    entity: ApiCredentialsEntity,
    cryptoManager: CryptoManagerPort,
): String? {
    if (entity.deleted) return null
    val encryptedKey = entity.encryptedApiKey ?: return null
    if (!cryptoManager.isDeviceKeyAvailable()) return null
    // Room-side read: Room bytes may predate AAD binding, so the legacy
    // null-AAD retry stays here (ENC-1389 deleted only the cloud-boundary
    // dual reads; the shared extension helpers went with them).
    val aad = AadContext("ApiCredentialsEntity", "encryptedApiKey", entity.id.value).toBytes()
    return cryptoManager
        .decrypt(encryptedKey, aad)
        .recoverCatching { cryptoManager.decrypt(encryptedKey, null).getOrThrow() }
        .getOrNull()
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}
