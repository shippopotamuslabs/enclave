package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.infrastructure.data.byok.ByokVaultPortImpl
import com.browntowndev.enclave.core.infrastructure.data.provided.FirebaseProvidedEndpointsPort
import com.browntowndev.enclave.core.infrastructure.data.provided.FirebaseProvidedInferenceTokenPort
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
    abstract fun bindProvidedEndpointsPort(
        impl: FirebaseProvidedEndpointsPort,
    ): ProvidedEndpointsPort

    @Binds
    @Singleton
    abstract fun bindByokVaultPort(
        impl: ByokVaultPortImpl,
    ): ByokVaultPort
}
