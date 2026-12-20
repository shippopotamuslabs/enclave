package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.cac.CacDaemonOverrideProvider
import com.browntowndev.enclave.core.infrastructure.data.cac.ReleaseCacDaemonOverrideProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ReleaseCacOverrideModule {
    @Binds
    @Singleton
    abstract fun bindCacDaemonOverrideProvider(
        impl: ReleaseCacDaemonOverrideProvider,
    ): CacDaemonOverrideProvider
}
