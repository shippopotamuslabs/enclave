package com.browntowndev.enclave.core.infrastructure.inference.di

import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.core.infrastructure.inference.repository.LiveProvidedCatalogRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class LiveProvidedCatalogModule {
    @Binds
    @Singleton
    abstract fun bindLiveProvidedCatalogRepository(
        impl: LiveProvidedCatalogRepositoryImpl,
    ): LiveProvidedCatalogPort
}
