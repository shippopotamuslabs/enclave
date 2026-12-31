package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.core.infrastructure.data.download.AndroidExternalFilesDirectory
import com.browntowndev.enclave.core.infrastructure.data.download.DataStoreOptionalPackDecisionStore
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionManager
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionState
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Download-session support bindings: the persisted session state, the
 * external-files directory downloads land in, and the optional-pack
 * decision store consulted before a session starts.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataDownloadSessionModule {
    @Binds
    @Singleton
    abstract fun bindExternalFilesDirectory(
        impl: AndroidExternalFilesDirectory,
    ): com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort

    @Binds
    @Singleton
    abstract fun bindDownloadSessionState(impl: DownloadSessionManager): DownloadSessionState

    @Binds
    @Singleton
    abstract fun bindOptionalPackDecisionPort(impl: DataStoreOptionalPackDecisionStore): OptionalPackDecisionPort
}
