package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.device.SnapdragonTierPort
import com.browntowndev.enclave.application.port.download.DownloadProgressParserPort
import com.browntowndev.enclave.application.port.download.DownloadWorkObserverPort
import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.application.port.inference.PipelineStateSerializer
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.application.port.media.MediaToolDefinitionFactoryPort
import com.browntowndev.enclave.application.port.media.SaveBinaryToDownloadsPort
import com.browntowndev.enclave.application.port.media.ShareMediaPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LiveVoiceProviderPort
import com.browntowndev.enclave.application.port.repository.MediaProviderPort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import com.browntowndev.enclave.application.port.repository.PipelineStatePort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.repository.ThemePreferencesPort
import com.browntowndev.enclave.application.port.repository.TransactionProvider
import com.browntowndev.enclave.application.port.repository.TtsProviderPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.core.infrastructure.data.device.AndroidDeviceMemoryProbePort
import com.browntowndev.enclave.core.infrastructure.data.device.SnapdragonTierPortImpl
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadProgressParserAdapter
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadWorkObserverAdapter
import com.browntowndev.enclave.core.infrastructure.data.download.ModelConfigFetcherImpl
import com.browntowndev.enclave.core.infrastructure.data.download.ModelDownloadOrchestratorImpl
import com.browntowndev.enclave.core.infrastructure.data.download.ModelFileScanner
import com.browntowndev.enclave.core.infrastructure.data.download.ModelPackVerifierImpl
import com.browntowndev.enclave.core.infrastructure.data.download.Sd15QnnPackInstaller
import com.browntowndev.enclave.core.infrastructure.data.download.UtilityModelFileResolver
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidSaveBinaryToDownloadsAdapter
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidShareMediaAdapter
import com.browntowndev.enclave.core.infrastructure.data.repository.ApiModelRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.DataStoreThemePreferencesRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.DefaultModelRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LiveVoiceProviderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MediaProviderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MediaToolDefinitionFactoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.PipelineStateRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.PipelineStateSerializerImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.RoomTransactionProvider
import com.browntowndev.enclave.core.infrastructure.data.repository.StudioRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.TtsProviderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodecPortImpl
import com.browntowndev.enclave.core.infrastructure.data.toolsearch.ToolSearchResolverImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Model, download, settings, and studio bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataModelRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindThemePreferencesRepository(impl: DataStoreThemePreferencesRepository): ThemePreferencesPort

    @Binds
    @Singleton
    abstract fun bindDownloadWorkObserverPort(impl: DownloadWorkObserverAdapter): DownloadWorkObserverPort

    @Binds
    @Singleton
    abstract fun bindDownloadProgressParserPort(impl: DownloadProgressParserAdapter): DownloadProgressParserPort

    @Binds
    @Singleton
    abstract fun bindPipelineStateRepository(impl: PipelineStateRepositoryImpl): PipelineStatePort

    @Binds
    @Singleton
    abstract fun bindPipelineStateSerializer(impl: PipelineStateSerializerImpl): PipelineStateSerializer

    @Binds
    @Singleton
    abstract fun bindToolArgumentsCodecPort(impl: ToolArgumentsCodecPortImpl): ToolArgumentsCodecPort

    @Binds
    @Singleton
    abstract fun bindMediaToolDefinitionFactoryPort(impl: MediaToolDefinitionFactoryImpl): MediaToolDefinitionFactoryPort

    @Binds
    @Singleton
    abstract fun bindToolSearchResolverPort(impl: ToolSearchResolverImpl): ToolSearchResolverPort

    @Binds
    @Singleton
    abstract fun bindTransactionProvider(impl: RoomTransactionProvider): TransactionProvider

    @Binds
    @Singleton
    abstract fun bindSnapdragonTierPort(impl: SnapdragonTierPortImpl): SnapdragonTierPort

    @Binds
    @Singleton
    abstract fun bindDeviceMemoryProbePort(impl: AndroidDeviceMemoryProbePort): DeviceMemoryProbePort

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
    abstract fun bindDefaultModelRepository(impl: DefaultModelRepositoryImpl): DefaultModelPort

    @Binds
    @Singleton
    abstract fun bindApiModelRepository(impl: ApiModelRepositoryImpl): ApiModelPort

    @Binds
    @Singleton
    abstract fun bindTtsProviderRepository(impl: TtsProviderRepositoryImpl): TtsProviderPort

    @Binds
    @Singleton
    abstract fun bindLiveVoiceProviderRepository(impl: LiveVoiceProviderRepositoryImpl): LiveVoiceProviderPort

    @Binds
    @Singleton
    abstract fun bindMediaProviderRepository(impl: MediaProviderRepositoryImpl): MediaProviderPort

    @Binds
    @Singleton
    abstract fun bindStudioRepository(impl: StudioRepositoryImpl): StudioPort

    @Binds
    @Singleton
    abstract fun bindMediaSaver(
        impl: com.browntowndev.enclave.core.infrastructure.data.media.AndroidMediaSaver,
    ): com.browntowndev.enclave.application.port.media.MediaSaverPort

    @Binds
    @Singleton
    abstract fun bindShareMediaPort(impl: AndroidShareMediaAdapter): ShareMediaPort

    @Binds
    @Singleton
    abstract fun bindSaveBinaryToDownloadsPort(impl: AndroidSaveBinaryToDownloadsAdapter): SaveBinaryToDownloadsPort

    @Binds
    @Singleton
    abstract fun bindShareRepository(
        impl: com.browntowndev.enclave.core.infrastructure.data.repository.FirestoreShareRepository,
    ): com.browntowndev.enclave.application.port.repository.SharePort
}
