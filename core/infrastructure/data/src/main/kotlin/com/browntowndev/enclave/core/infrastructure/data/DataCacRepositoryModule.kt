package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.cac.CacArtifactIngestSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacArtifactPort
import com.browntowndev.enclave.application.port.cac.CacEffectiveEndpointPort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.core.infrastructure.data.cac.CacEndpointResolver
import com.browntowndev.enclave.core.infrastructure.data.cac.CacGatewayUrlProvider
import com.browntowndev.enclave.core.infrastructure.data.cac.CacGitHubConnectionPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacGitHubPrPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacSessionPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacArtifactPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacArtifactIngestScheduler
import com.browntowndev.enclave.core.infrastructure.data.cac.CacWorkingDiffPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.FirebaseCacGatewayUrlProvider
import com.browntowndev.enclave.core.infrastructure.data.security.CacCredentialPortImpl
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Coding-assistant session bindings. Moved unchanged from DataModule (ENC-797).
 * HTTP-backed impl construction lives in [DataCacHttpImplModule]; environment
 * and lifecycle bindings live in [DataCacLifecycleModule].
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
    abstract fun bindCacArtifactPort(impl: CacArtifactPortImpl): CacArtifactPort

    @Binds
    @Singleton
    abstract fun bindCacArtifactIngestSchedulerPort(
        impl: WorkManagerCacArtifactIngestScheduler,
    ): CacArtifactIngestSchedulerPort

    @Binds
    @Singleton
    abstract fun bindGitHubPrPort(impl: CacGitHubPrPortImpl): GitHubPrPort

    companion object {
        @Provides
        @Singleton
        fun provideCacChatBindingDao(database: EnclaveDatabase): CacChatBindingDao = database.cacChatBindingDao()
    }
}
