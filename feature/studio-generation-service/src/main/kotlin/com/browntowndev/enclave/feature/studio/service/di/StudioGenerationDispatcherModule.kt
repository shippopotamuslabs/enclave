package com.browntowndev.enclave.feature.studio.service.di

import com.browntowndev.enclave.application.port.media.StudioGenerationDispatcherPort
import com.browntowndev.enclave.feature.studio.service.AndroidStudioGenerationDispatcher
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class StudioGenerationDispatcherModule {
    @Binds
    @Singleton
    abstract fun bindStudioGenerationDispatcher(impl: AndroidStudioGenerationDispatcher): StudioGenerationDispatcherPort
}
