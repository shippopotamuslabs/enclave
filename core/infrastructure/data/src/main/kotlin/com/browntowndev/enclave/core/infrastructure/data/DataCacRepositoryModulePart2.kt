package com.browntowndev.enclave.core.infrastructure.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.application.port.cac.CacIdleSessionSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacPendingStopSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.qualifier.CacHttpClient
import com.browntowndev.enclave.application.services.cac.CacSessionLifecycleService
import com.browntowndev.enclave.core.infrastructure.data.cac.CacChatBindingStore
import com.browntowndev.enclave.core.infrastructure.data.cac.CacEndpointResolver
import com.browntowndev.enclave.core.infrastructure.data.cac.CacEnvironmentManagementPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacGitHubConnectionPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacGitHubPrPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacMcpClient
import com.browntowndev.enclave.core.infrastructure.data.cac.CacArtifactPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacWorkingDiffPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacIdleSessionScheduler
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacPendingStopScheduler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

/**
 * Remaining coding-assistant session bindings, split from
 * DataCacRepositoryModule for ENC-938 (TooManyFunctions). Bindings unchanged.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataCacRepositoryModulePart2 {
    companion object {
        @Provides
        @Singleton
        fun provideGitHubConnectionPortImpl(
            @CacHttpClient okHttpClient: OkHttpClient,
            endpointResolver: CacEndpointResolver,
        ): CacGitHubConnectionPortImpl = CacGitHubConnectionPortImpl(okHttpClient, endpointResolver)

        @Provides
        @Singleton
        fun provideCacWorkingDiffPortImpl(
            @CacHttpClient okHttpClient: OkHttpClient,
            endpointResolver: CacEndpointResolver,
        ): CacWorkingDiffPortImpl = CacWorkingDiffPortImpl(okHttpClient, endpointResolver)

        @Provides
        @Singleton
        fun provideCacArtifactPortImpl(
            @CacHttpClient okHttpClient: OkHttpClient,
            endpointResolver: CacEndpointResolver,
        ): CacArtifactPortImpl = CacArtifactPortImpl(okHttpClient, endpointResolver)

        @Provides
        @Singleton
        fun provideCacGitHubPrPortImpl(
            @CacHttpClient okHttpClient: OkHttpClient,
            endpointResolver: CacEndpointResolver,
        ): CacGitHubPrPortImpl = CacGitHubPrPortImpl(okHttpClient, endpointResolver)

        @Provides
        @Singleton
        fun provideCacEnvironmentManagementPortImpl(
            @CacHttpClient okHttpClient: OkHttpClient,
            endpointResolver: CacEndpointResolver,
            mcpClient: CacMcpClient,
            dataStore: DataStore<Preferences>,
        ): CacEnvironmentManagementPortImpl =
            CacEnvironmentManagementPortImpl(
                okHttpClient = okHttpClient,
                endpointResolver = endpointResolver,
                mcpClient = mcpClient,
                dataStore = dataStore,
            )
    }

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
