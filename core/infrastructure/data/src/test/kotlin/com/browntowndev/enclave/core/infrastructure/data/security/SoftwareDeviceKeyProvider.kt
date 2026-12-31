package com.browntowndev.enclave.core.infrastructure.data.security

import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Shared software [DeviceKeyProvider] for data-layer tests (ENC-1373). Replaces the
 * deleted `CryptoManagerImpl` constructions: format round-trip tests drive the real
 * [DeviceKeyCryptoManager] over this fixed AES key.
 */
internal class SoftwareDeviceKeyProvider(
    private val key: SecretKey = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES"),
) : DeviceKeyProvider {
    override fun getOrCreateKey(): SecretKey = key

    override fun evict() = Unit
}

/** Provider that always fails, so the manager reports no cached key (locked store). */
internal class UnavailableDeviceKeyProvider : DeviceKeyProvider {
    override fun getOrCreateKey(): SecretKey = throw IllegalStateException("keystore unavailable")

    override fun evict() = Unit
}
