package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.download.ModelConfig

/**
 * Port interface for device environment checks.
 * Implemented by DeviceEnvironmentRepository in the data layer.
 */
interface DeviceEnvironmentPort {
    /**
     * Check if device is connected to WiFi.
     */
    suspend fun isWifiConnected(): Boolean

    /**
     * Check if device has required storage space.
     * @param requiredBytes Minimum required storage in bytes; defaults to the
     * model-download threshold, which is what every production caller needs.
     * @return true if device has at least requiredBytes available
     */
    suspend fun hasRequiredStorage(requiredBytes: Long = ModelConfig.REQUIRED_FREE_SPACE_BYTES): Boolean

    /**
     * Check if network connection is available (internet access).
     */
    suspend fun isNetworkAvailable(): Boolean
}

/**
 * No-op implementation of [DeviceEnvironmentPort] that assumes all checks succeed.
 * Useful for tests and fallback/default construction.
 */
object NoopDeviceEnvironmentRepository : DeviceEnvironmentPort {
    override suspend fun isWifiConnected(): Boolean = true

    override suspend fun hasRequiredStorage(requiredBytes: Long): Boolean = true

    override suspend fun isNetworkAvailable(): Boolean = true
}
