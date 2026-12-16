package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.core.infrastructure.data.repository.DeviceEnvironmentRepository
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.device.SnapdragonTierPort
import com.browntowndev.enclave.core.infrastructure.data.device.AndroidDeviceMemoryProbePort
import com.browntowndev.enclave.core.infrastructure.data.device.SnapdragonTierPortImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Device capability bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataDeviceRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindDeviceEnvironmentRepository(impl: DeviceEnvironmentRepository): DeviceEnvironmentPort

    @Binds
    @Singleton
    abstract fun bindSnapdragonTierPort(impl: SnapdragonTierPortImpl): SnapdragonTierPort

    @Binds
    @Singleton
    abstract fun bindDeviceMemoryProbePort(impl: AndroidDeviceMemoryProbePort): DeviceMemoryProbePort
}
