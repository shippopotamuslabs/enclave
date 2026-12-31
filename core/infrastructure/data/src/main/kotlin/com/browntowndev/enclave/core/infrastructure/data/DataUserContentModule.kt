package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.core.infrastructure.data.content.RemoteUserContentPort
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** User-content port binding (ENC-1386). */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataUserContentModule {
    @Binds
    @Singleton
    abstract fun bindUserContentPort(impl: RemoteUserContentPort): UserContentPort
}
