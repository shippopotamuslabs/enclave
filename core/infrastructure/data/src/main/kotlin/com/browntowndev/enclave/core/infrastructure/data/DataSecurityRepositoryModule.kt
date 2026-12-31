package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyProviderImpl
import com.browntowndev.enclave.core.infrastructure.data.security.CryptoAtRestEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.LocalVaultMetadataStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Biometric, vault, and encryption bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataSecurityRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindBiometricPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.security.AndroidBiometricManager,
    ): com.browntowndev.enclave.application.port.security.BiometricPort

    @Binds
    @Singleton
    abstract fun bindBiometricCipherPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.security.AndroidBiometricManager,
    ): com.browntowndev.enclave.application.port.security.BiometricCipherPort

    @Binds
    @Singleton
    abstract fun bindApiKeyProvider(impl: ApiKeyProviderImpl): ApiKeyProviderPort

    // Device-key binding lands with ENC-1364 vault deletion.
    @Binds
    @Singleton
    abstract fun bindCryptoManager(
        impl: com.browntowndev.enclave.core.infrastructure.data.security.CryptoManagerImpl,
    ): com.browntowndev.enclave.application.port.security.CryptoManagerPort

    @Binds
    @Singleton
    abstract fun bindLocalDataEncryptionService(impl: CryptoAtRestEncryptionService): LocalDataEncryptionService

    @Binds
    @Singleton
    abstract fun bindVaultMetadataPort(impl: LocalVaultMetadataStore): VaultMetadataPort

    @Binds
    abstract fun bindSensitiveRoomRepairSink(
        impl: com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier,
    ): SensitiveRoomRepairSink
}
