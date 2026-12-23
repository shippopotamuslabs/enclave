package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.media.MediaToolDefinitionFactoryPort
import com.browntowndev.enclave.application.port.media.SaveBinaryToDownloadsPort
import com.browntowndev.enclave.application.port.media.ShareMediaPort
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioRecordFactory
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidSaveBinaryToDownloadsAdapter
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidShareMediaAdapter
import com.browntowndev.enclave.core.infrastructure.data.media.AudioRecordFactory
import com.browntowndev.enclave.core.infrastructure.data.repository.MediaToolDefinitionFactoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Remaining attachment, audio, and media-share bindings, split from
 * DataMediaRepositoryModule for ENC-938 (TooManyFunctions). Bindings unchanged.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataMediaRepositoryModulePart2 {
    @Binds
    @Singleton
    abstract fun bindAudioRecordFactory(impl: AndroidAudioRecordFactory): AudioRecordFactory

    @Binds
    @Singleton
    abstract fun bindMediaToolDefinitionFactoryPort(impl: MediaToolDefinitionFactoryImpl): MediaToolDefinitionFactoryPort

    @Binds
    @Singleton
    abstract fun bindMediaSaver(
        impl: com.browntowndev.enclave.core.infrastructure.data.media.AndroidMediaSaver,
    ): com.browntowndev.enclave.application.port.media.MediaSaverPort

    @Binds
    @Singleton
    abstract fun bindShareMediaPort(impl: AndroidShareMediaAdapter): ShareMediaPort

    @Binds
    @Singleton
    abstract fun bindSaveBinaryToDownloadsPort(impl: AndroidSaveBinaryToDownloadsAdapter): SaveBinaryToDownloadsPort
}
