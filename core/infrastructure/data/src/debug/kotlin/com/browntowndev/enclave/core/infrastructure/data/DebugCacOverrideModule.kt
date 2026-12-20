package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.cac.CacDaemonOverrideProvider
import com.browntowndev.enclave.core.infrastructure.data.cac.DebugCacDaemonOverrideProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DebugCacOverrideModule {
    @Binds
    @Singleton
    abstract fun bindCacDaemonOverrideProvider(
        impl: DebugCacDaemonOverrideProvider,
    ): CacDaemonOverrideProvider
}
