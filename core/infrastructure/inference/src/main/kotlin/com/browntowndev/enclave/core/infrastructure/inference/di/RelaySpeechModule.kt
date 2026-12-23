package com.browntowndev.enclave.core.infrastructure.inference.di

import com.browntowndev.enclave.application.port.inference.StreamingSttPort
import com.browntowndev.enclave.core.infrastructure.inference.speech.RelaySttClientImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Streaming relay STT binding (ENC-1166). */
@Module
@InstallIn(SingletonComponent::class)
abstract class RelaySpeechModule {
    @Binds
    @Singleton
    abstract fun bindStreamingSttPort(
        impl: RelaySttClientImpl,
    ): StreamingSttPort
}
