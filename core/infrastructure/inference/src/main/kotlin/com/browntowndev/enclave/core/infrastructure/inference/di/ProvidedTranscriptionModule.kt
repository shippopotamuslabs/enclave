package com.browntowndev.enclave.core.infrastructure.inference.di

import com.browntowndev.enclave.application.port.inference.ProvidedTranscriptionPort
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedTranscriptionClientImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Provided one-shot transcription binding (ENC-1157). */
@Module
@InstallIn(SingletonComponent::class)
abstract class ProvidedTranscriptionModule {
    @Binds
    @Singleton
    abstract fun bindProvidedTranscriptionPort(
        impl: ProvidedTranscriptionClientImpl,
    ): ProvidedTranscriptionPort
}
