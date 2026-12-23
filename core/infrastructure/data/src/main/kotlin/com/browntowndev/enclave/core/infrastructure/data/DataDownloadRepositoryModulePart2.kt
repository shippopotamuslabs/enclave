package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.data.download.AndroidExternalFilesDirectory
import com.browntowndev.enclave.core.infrastructure.data.download.DataStoreOptionalPackDecisionStore
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionManager
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionState
import com.browntowndev.enclave.core.infrastructure.data.download.Sd15QnnPackInstaller
import com.browntowndev.enclave.core.infrastructure.data.download.UtilityModelFileResolver
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Remaining model download and pack bindings, split from
 * DataDownloadRepositoryModule for ENC-938 (TooManyFunctions). Bindings unchanged.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataDownloadRepositoryModulePart2 {
    @Binds
    @Singleton
    abstract fun bindQnnPackInstaller(impl: Sd15QnnPackInstaller): QnnPackInstallerPort

    @Binds
    @Singleton
    abstract fun bindUtilityModelFileResolver(impl: UtilityModelFileResolver): UtilityModelFilePort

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
