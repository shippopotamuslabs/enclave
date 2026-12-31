package com.browntowndev.enclave.core.infrastructure.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.browntowndev.enclave.application.qualifier.CacHttpClient
import com.browntowndev.enclave.core.infrastructure.data.cac.CacArtifactPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacEndpointResolver
import com.browntowndev.enclave.core.infrastructure.data.cac.CacEnvironmentManagementPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacGitHubConnectionPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacGitHubPrPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacMcpClient
import com.browntowndev.enclave.core.infrastructure.data.cac.CacWorkingDiffPortImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

/**
 * Constructs the HTTP-backed coding-assistant port implementations with the
 * qualified CAC client and endpoint resolver. The port bindings themselves
 * live in [DataCacRepositoryModule] and [DataCacLifecycleModule].
 */
@Module
@InstallIn(SingletonComponent::class)
object DataCacHttpImplModule {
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
