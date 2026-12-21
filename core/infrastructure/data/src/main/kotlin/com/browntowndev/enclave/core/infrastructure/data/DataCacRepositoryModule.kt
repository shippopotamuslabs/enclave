package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacEffectiveEndpointPort
import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.application.port.cac.CacIdleSessionSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacPendingStopSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.application.services.cac.CacSessionLifecycleService
import com.browntowndev.enclave.core.infrastructure.data.cac.CacChatBindingStore
import com.browntowndev.enclave.core.infrastructure.data.cac.CacEndpointResolver
import com.browntowndev.enclave.core.infrastructure.data.cac.CacEnvironmentManagementPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacGitHubConnectionPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacGitHubPrPortImpl
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.browntowndev.enclave.core.infrastructure.data.cac.CacGatewayUrlProvider
import com.browntowndev.enclave.core.infrastructure.data.cac.CacMcpClient
import com.browntowndev.enclave.core.infrastructure.data.cac.CacSessionPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacWorkingDiffPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.FirebaseCacGatewayUrlProvider
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacIdleSessionScheduler
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacPendingStopScheduler
import com.browntowndev.enclave.core.infrastructure.data.security.CacCredentialPortImpl
import com.browntowndev.enclave.application.qualifier.CacHttpClient
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

/**
 * Coding-assistant session bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataCacRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindCacCredentialPort(impl: CacCredentialPortImpl): CacCredentialPort

    @Binds
    @Singleton
    abstract fun bindCacSessionPort(impl: CacSessionPortImpl): CacSessionPort

    @Binds
    @Singleton
    abstract fun bindCacGatewayUrlProvider(impl: FirebaseCacGatewayUrlProvider): CacGatewayUrlProvider

    @Binds
    @Singleton
    abstract fun bindCacEffectiveEndpointPort(impl: CacEndpointResolver): CacEffectiveEndpointPort

    @Binds
    @Singleton
    abstract fun bindGitHubConnectionPort(impl: CacGitHubConnectionPortImpl): GitHubConnectionPort

    @Binds
    @Singleton
    abstract fun bindCacWorkingDiffPort(impl: CacWorkingDiffPortImpl): CacWorkingDiffPort

    @Binds
    @Singleton
    abstract fun bindGitHubPrPort(impl: CacGitHubPrPortImpl): GitHubPrPort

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
