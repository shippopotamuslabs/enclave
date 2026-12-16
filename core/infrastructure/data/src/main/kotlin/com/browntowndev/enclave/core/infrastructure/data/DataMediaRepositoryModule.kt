package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.media.AudioPlayerPort
import com.browntowndev.enclave.application.port.media.ImageAttachmentStoragePort
import com.browntowndev.enclave.application.port.media.StreamingAudioPlayerPort
import com.browntowndev.enclave.application.port.media.VoiceChatAudioRoutePort
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioCapture
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioPlayer
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioRecordFactory
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidStreamingAudioPlayer
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidVoiceChatAudioRoute
import com.browntowndev.enclave.core.infrastructure.data.media.AudioRecordFactory
import com.browntowndev.enclave.core.infrastructure.data.media.CachedImageAttachmentStorage
import com.browntowndev.enclave.application.port.media.MediaToolDefinitionFactoryPort
import com.browntowndev.enclave.application.port.media.SaveBinaryToDownloadsPort
import com.browntowndev.enclave.application.port.media.ShareMediaPort
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidSaveBinaryToDownloadsAdapter
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidShareMediaAdapter
import com.browntowndev.enclave.core.infrastructure.data.repository.MediaToolDefinitionFactoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Attachment, audio, and media-share bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataMediaRepositoryModule {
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
