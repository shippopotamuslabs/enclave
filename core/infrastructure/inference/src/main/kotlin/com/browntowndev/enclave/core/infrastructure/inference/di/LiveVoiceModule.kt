package com.browntowndev.enclave.core.infrastructure.inference.di

import com.browntowndev.enclave.application.port.media.LiveVoicePort
import com.browntowndev.enclave.application.port.media.RealtimeAudioCapturePort
import com.browntowndev.enclave.core.infrastructure.inference.liveVoice.LiveVoicePortImpl
import com.browntowndev.enclave.core.infrastructure.inference.media.RealtimeAudioCaptureImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class LiveVoiceModule {
    @Binds
    @Singleton
    abstract fun bindLiveVoicePort(impl: LiveVoicePortImpl): LiveVoicePort

    @Binds
    @Singleton
    abstract fun bindRealtimeAudioCapturePort(impl: RealtimeAudioCaptureImpl): RealtimeAudioCapturePort
}
