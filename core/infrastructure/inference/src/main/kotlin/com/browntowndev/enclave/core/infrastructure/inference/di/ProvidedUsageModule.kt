package com.browntowndev.enclave.core.infrastructure.inference.di

import com.browntowndev.enclave.application.port.inference.ProvidedMonthlyUsagePort
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedUsageClientImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Provided monthly-usage read binding (ENC-1155). */
@Module
@InstallIn(SingletonComponent::class)
abstract class ProvidedUsageModule {
    @Binds
    @Singleton
    abstract fun bindProvidedMonthlyUsagePort(
        impl: ProvidedUsageClientImpl,
    ): ProvidedMonthlyUsagePort
}
