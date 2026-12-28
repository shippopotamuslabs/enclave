package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.InferenceTelemetryPort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.SteerHandoffPort
import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.application.usecase.chat.MessagePortSteerHandoffWriter
import com.browntowndev.enclave.core.infrastructure.data.repository.AllowedExtractUrlStore
import com.browntowndev.enclave.core.infrastructure.data.repository.ChatRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.ExtractedUrlTracker
import com.browntowndev.enclave.core.infrastructure.data.repository.InferenceTelemetryRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MemoriesRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MessageRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.OutboundToolConfirmationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.repository.ProviderAuthPromptCoordinator
import com.browntowndev.enclave.core.infrastructure.data.repository.RoomTurnSteerStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Chat, message, memory, and outbound-tool bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataChatRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindChatRepository(impl: ChatRepositoryImpl): ChatPort

    @Binds
    @Singleton
    abstract fun bindTurnSteerPort(impl: RoomTurnSteerStore): TurnSteerPort

    @Binds
    @Singleton
    abstract fun bindSteerHandoffWriter(impl: MessagePortSteerHandoffWriter): SteerHandoffPort

    @Binds
    @Singleton
    abstract fun bindMessageRepository(impl: MessageRepositoryImpl): MessagePort

    @Binds
    @Singleton
    abstract fun bindMemoriesRepository(impl: MemoriesRepositoryImpl): MemoriesPort

    @Binds
    @Singleton
    abstract fun bindInferenceTelemetryRepository(impl: InferenceTelemetryRepositoryImpl): InferenceTelemetryPort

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
    abstract fun bindProviderAuthPromptPort(
        impl: ProviderAuthPromptCoordinator,
    ): com.browntowndev.enclave.application.port.inference.ProviderAuthPromptPort
}
