package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.application.port.cac.CacIdleSessionSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacPendingStopSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.services.cac.CacSessionLifecycleService
import com.browntowndev.enclave.core.infrastructure.data.cac.CacChatBindingStore
import com.browntowndev.enclave.core.infrastructure.data.cac.CacEnvironmentManagementPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacIdleSessionScheduler
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacPendingStopScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Coding-assistant environment, session lifecycle, and scheduler bindings.
 * HTTP-backed implementation construction lives in [DataCacHttpImplModule];
 * the remaining port bindings live in [DataCacRepositoryModule].
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataCacLifecycleModule {
    @Binds
    @Singleton
    abstract fun bindCacEnvironmentManagementPort(impl: CacEnvironmentManagementPortImpl): CacEnvironmentManagementPort

    @Binds
    @Singleton
    abstract fun bindCacSessionLifecyclePort(impl: CacSessionLifecycleService): CacSessionLifecyclePort

    @Binds
    @Singleton
    abstract fun bindCacChatBindingStorePort(impl: CacChatBindingStore): CacChatBindingStorePort

    @Binds
    @Singleton
    abstract fun bindCacPendingStopScheduler(impl: WorkManagerCacPendingStopScheduler): CacPendingStopSchedulerPort

    @Binds
    @Singleton
    abstract fun bindCacIdleSessionScheduler(impl: WorkManagerCacIdleSessionScheduler): CacIdleSessionSchedulerPort
}
