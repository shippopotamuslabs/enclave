package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.media.AudioPlayerPort
import com.browntowndev.enclave.application.port.media.ImageAttachmentStoragePort
import com.browntowndev.enclave.application.port.media.StreamingAudioPlayerPort
import com.browntowndev.enclave.application.port.media.VoiceChatAudioRoutePort
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioCapture
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioPlayer
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidStreamingAudioPlayer
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidVoiceChatAudioRoute
import com.browntowndev.enclave.core.infrastructure.data.media.CachedImageAttachmentStorage
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Attachment, audio, and media-share bindings. Moved unchanged from DataModule (ENC-797).
 * ENC-938: split to stay under the TooManyFunctions threshold; bindings unchanged.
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
}
