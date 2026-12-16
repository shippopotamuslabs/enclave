package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.download.ModelFileIntegrityVerifierImpl
import com.browntowndev.enclave.application.port.download.DownloadProgressParserPort
import com.browntowndev.enclave.application.port.download.DownloadWorkObserverPort
import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadProgressParserAdapter
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadWorkObserverAdapter
import com.browntowndev.enclave.core.infrastructure.data.download.ModelConfigFetcherImpl
import com.browntowndev.enclave.core.infrastructure.data.download.ModelDownloadOrchestratorImpl
import com.browntowndev.enclave.core.infrastructure.data.download.ModelFileScanner
import com.browntowndev.enclave.core.infrastructure.data.download.ModelPackVerifierImpl
import com.browntowndev.enclave.core.infrastructure.data.download.Sd15QnnPackInstaller
import com.browntowndev.enclave.core.infrastructure.data.download.UtilityModelFileResolver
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
 * Model download and pack bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataDownloadRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindModelFileIntegrityVerifier(
        impl: ModelFileIntegrityVerifierImpl,
    ): com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort

    @Binds
    @Singleton
    abstract fun bindDownloadWorkObserverPort(impl: DownloadWorkObserverAdapter): DownloadWorkObserverPort

    @Binds
    @Singleton
    abstract fun bindDownloadProgressParserPort(impl: DownloadProgressParserAdapter): DownloadProgressParserPort

    @Binds
    @Singleton
    abstract fun bindModelDownloadOrchestrator(impl: ModelDownloadOrchestratorImpl): ModelDownloadOrchestratorPort

    @Binds
    @Singleton
    abstract fun bindModelFileScanner(impl: ModelFileScanner): ModelFileScannerPort

    @Binds
    @Singleton
    abstract fun bindModelConfigFetcher(impl: ModelConfigFetcherImpl): ModelConfigFetcherPort

    @Binds
    @Singleton
    abstract fun bindModelPackVerifier(impl: ModelPackVerifierImpl): ModelPackVerifierPort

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
