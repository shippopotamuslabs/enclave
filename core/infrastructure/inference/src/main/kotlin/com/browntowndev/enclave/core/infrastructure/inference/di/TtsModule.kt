package com.browntowndev.enclave.core.infrastructure.inference.di

import com.browntowndev.enclave.application.port.inference.TtsServiceFactoryPort
import com.browntowndev.enclave.application.port.media.TtsMediaStreamFactoryPort
import com.browntowndev.enclave.core.infrastructure.inference.tts.TtsServiceFactory
import com.browntowndev.enclave.core.infrastructure.inference.tts.media.TtsMediaStreamFactory
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class TtsModule {
    @Binds
    @Singleton
    abstract fun bindTtsServiceFactory(impl: TtsServiceFactory): TtsServiceFactoryPort

    @Binds
    @Singleton
    abstract fun bindTtsMediaStreamFactory(impl: TtsMediaStreamFactory): TtsMediaStreamFactoryPort
}
