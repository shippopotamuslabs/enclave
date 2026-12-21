package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.inference.ProvidedInferenceEndpointPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.ProvidedUsageEndpointPort
import com.browntowndev.enclave.core.infrastructure.data.provided.FirebaseProvidedInferenceEndpointPort
import com.browntowndev.enclave.core.infrastructure.data.provided.FirebaseProvidedInferenceTokenPort
import com.browntowndev.enclave.core.infrastructure.data.provided.FirebaseProvidedUsageEndpointPort
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Provided (inference-proxy) bindings (ENC-1148): Firebase ID-token and
 * endpoint ports consumed by `:core:infrastructure:inference`.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class ProvidedInferenceModule {
    @Binds
    @Singleton
    abstract fun bindProvidedInferenceTokenPort(
        impl: FirebaseProvidedInferenceTokenPort,
    ): ProvidedInferenceTokenPort

    @Binds
    @Singleton
    abstract fun bindProvidedInferenceEndpointPort(
        impl: FirebaseProvidedInferenceEndpointPort,
    ): ProvidedInferenceEndpointPort

    @Binds
    @Singleton
    abstract fun bindProvidedUsageEndpointPort(
        impl: FirebaseProvidedUsageEndpointPort,
    ): ProvidedUsageEndpointPort
}
