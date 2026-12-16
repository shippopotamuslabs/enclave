package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.auth.AuthManager
import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.media.AudioPlayerPort
import com.browntowndev.enclave.application.port.media.ImageAttachmentStoragePort
import com.browntowndev.enclave.application.port.media.StreamingAudioPlayerPort
import com.browntowndev.enclave.application.port.media.VoiceChatAudioRoutePort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.InferenceTelemetryPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.ModelConfigProvider
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.repository.UtilityModelPort
import com.browntowndev.enclave.core.infrastructure.data.auth.FirebaseGoogleAuthManager
import com.browntowndev.enclave.core.infrastructure.data.download.ModelFileIntegrityVerifierImpl
import com.browntowndev.enclave.core.infrastructure.data.entitlement.FirebaseEntitlementPort
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioCapture
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioPlayer
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioRecordFactory
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidStreamingAudioPlayer
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidVoiceChatAudioRoute
import com.browntowndev.enclave.core.infrastructure.data.media.AudioRecordFactory
import com.browntowndev.enclave.core.infrastructure.data.media.CachedImageAttachmentStorage
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreDataSource
import com.browntowndev.enclave.core.infrastructure.data.repository.ActiveModelProviderImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.AllowedExtractUrlStore
import com.browntowndev.enclave.core.infrastructure.data.repository.ChatRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.DeviceEnvironmentRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.ExtractedUrlTracker
import com.browntowndev.enclave.core.infrastructure.data.repository.InferenceTelemetryRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LocalModelRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MemoriesRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MessageRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.ModelConfigProviderImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.OutboundToolConfirmationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.repository.SettingsRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.UtilityModelRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Account, chat, message, and device bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindAuthManager(impl: FirebaseGoogleAuthManager): AuthManager

    @Binds
    @Singleton
    abstract fun bindCloudSyncPort(impl: FirestoreDataSource): CloudSyncPort

    @Binds
    @Singleton
    abstract fun bindEntitlementPort(impl: FirebaseEntitlementPort): EntitlementPort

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
    abstract fun bindCleanupRepository(
        impl: com.browntowndev.enclave.core.infrastructure.data.repository.CleanupRepositoryImpl,
    ): com.browntowndev.enclave.application.port.repository.CleanupPort

    @Binds
    @Singleton
    abstract fun bindChatRepository(impl: ChatRepositoryImpl): ChatPort

    @Binds
    @Singleton
    abstract fun bindInferenceTelemetryRepository(impl: InferenceTelemetryRepositoryImpl): InferenceTelemetryPort

    @Binds
    @Singleton
    abstract fun bindMessageRepository(impl: MessageRepositoryImpl): MessagePort

    @Binds
    @Singleton
    abstract fun bindMemoriesRepository(impl: MemoriesRepositoryImpl): MemoriesPort

    @Binds
    @Singleton
    abstract fun bindExtractedUrlTracker(impl: ExtractedUrlTracker): ExtractedUrlTrackerPort

    @Binds
    @Singleton
    abstract fun bindAllowedExtractUrlStore(
        impl: AllowedExtractUrlStore,
    ): com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort

    @Binds
    @Singleton
    abstract fun bindOutboundToolConfirmationPort(
        impl: OutboundToolConfirmationCoordinator,
    ): com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort

    @Binds
    @Singleton
    abstract fun bindModelFileIntegrityVerifier(
        impl: ModelFileIntegrityVerifierImpl,
    ): com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort

    @Binds
    @Singleton
    abstract fun bindDeviceEnvironmentRepository(impl: DeviceEnvironmentRepository): DeviceEnvironmentPort

    @Binds
    @Singleton
    abstract fun bindImageAttachmentStorage(impl: CachedImageAttachmentStorage): ImageAttachmentStoragePort

    @Binds
    @Singleton
    abstract fun bindFileAttachmentPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.media.AndroidFileAttachmentPort,
    ): com.browntowndev.enclave.application.port.media.FileAttachmentPort

    @Binds
    @Singleton
    abstract fun bindAudioCapture(impl: AndroidAudioCapture): AudioCapturePort

    @Binds
    @Singleton
    abstract fun bindAudioPlayer(impl: AndroidAudioPlayer): AudioPlayerPort

    @Binds
    @Singleton
    abstract fun bindStreamingAudioPlayer(impl: AndroidStreamingAudioPlayer): StreamingAudioPlayerPort

    @Binds
    @Singleton
    abstract fun bindVoiceChatAudioRoute(impl: AndroidVoiceChatAudioRoute): VoiceChatAudioRoutePort

    @Binds
    @Singleton
    abstract fun bindAudioRecordFactory(impl: AndroidAudioRecordFactory): AudioRecordFactory

    @Binds
    @Singleton
    abstract fun bindModelRegistry(impl: LocalModelRepositoryImpl): LocalModelPort

    @Binds
    @Singleton
    abstract fun bindUtilityModelRepository(impl: UtilityModelRepositoryImpl): UtilityModelPort

    @Binds
    @Singleton
    abstract fun bindModelConfigProvider(impl: ModelConfigProviderImpl): ModelConfigProvider

    @Binds
    @Singleton
    abstract fun bindActiveModelProvider(impl: ActiveModelProviderImpl): ActiveModelProviderPort

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsPort
}
