package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacConnectionTesterPort
import com.browntowndev.enclave.application.port.cac.CacIdleSessionSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacPendingStopSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.SyncOrchestrator
import com.browntowndev.enclave.application.port.repository.UiSelectionPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.application.port.update.UpdateCheckPreferencesPort
import com.browntowndev.enclave.application.port.update.UpdateMetadataPort
import com.browntowndev.enclave.application.services.cac.CacSessionLifecycleService
import com.browntowndev.enclave.core.infrastructure.data.cac.CacChatBindingStore
import com.browntowndev.enclave.core.infrastructure.data.cac.CacConnectionTesterPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacSessionPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacIdleSessionScheduler
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacPendingStopScheduler
import com.browntowndev.enclave.core.infrastructure.data.download.AndroidExternalFilesDirectory
import com.browntowndev.enclave.core.infrastructure.data.download.DataStoreOptionalPackDecisionStore
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionManager
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionState
import com.browntowndev.enclave.core.infrastructure.data.inference.RoomCommittedInferencePromptStore
import com.browntowndev.enclave.core.infrastructure.data.repository.CompositeToolExecutor
import com.browntowndev.enclave.core.infrastructure.data.repository.ToolExecutionEventBus
import com.browntowndev.enclave.core.infrastructure.data.repository.UiSelectionRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyProviderImpl
import com.browntowndev.enclave.core.infrastructure.data.security.CacCredentialPortImpl
import com.browntowndev.enclave.core.infrastructure.data.security.CryptoAtRestEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.LocalVaultMetadataStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncOrchestratorImpl
import com.browntowndev.enclave.core.infrastructure.data.update.DataStoreUpdateCheckPreferences
import com.browntowndev.enclave.core.infrastructure.data.update.GitHubLatestReleaseClient
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Security, assistant session, profile, and sync bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataPlatformRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindApiKeyProvider(impl: ApiKeyProviderImpl): ApiKeyProviderPort

    @Binds
    @Singleton
    abstract fun bindCacCredentialPort(impl: CacCredentialPortImpl): CacCredentialPort

    @Binds
    @Singleton
    abstract fun bindCacSessionPort(impl: CacSessionPortImpl): CacSessionPort

    @Binds
    @Singleton
    abstract fun bindCacConnectionTesterPort(impl: CacConnectionTesterPortImpl): CacConnectionTesterPort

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

    @Binds
    @Singleton
    abstract fun bindCryptoManager(
        impl: com.browntowndev.enclave.core.infrastructure.data.security.CryptoManagerImpl,
    ): com.browntowndev.enclave.application.port.security.CryptoManagerPort

    @Binds
    @Singleton
    abstract fun bindLocalDataEncryptionService(impl: CryptoAtRestEncryptionService): LocalDataEncryptionService

    @Binds
    @Singleton
    abstract fun bindVaultMetadataPort(impl: LocalVaultMetadataStore): VaultMetadataPort

    @Binds
    @Singleton
    abstract fun bindToolExecutor(impl: CompositeToolExecutor): ToolExecutorPort

    @Binds
    @Singleton
    abstract fun bindToolExecutionEventPort(impl: ToolExecutionEventBus): ToolExecutionEventPort

    @Binds
    @Singleton
    abstract fun bindEmbeddingProgressPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingProgressManager,
    ): com.browntowndev.enclave.application.port.repository.EmbeddingProgressPort

    @Binds
    @Singleton
    abstract fun bindCommittedInferencePromptPort(impl: RoomCommittedInferencePromptStore): CommittedInferencePromptPort

    @Binds
    abstract fun bindSensitiveRoomRepairSink(
        impl: com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier,
    ): SensitiveRoomRepairSink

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
    abstract fun bindProfileExportStorage(
        impl: com.browntowndev.enclave.core.infrastructure.data.profile.AndroidProfileExportStorage,
    ): com.browntowndev.enclave.application.port.profile.ProfileExportStoragePort

    @Binds
    @Singleton
    abstract fun bindProfileExportIngestionPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.profile.ProfileExportIngestionService,
    ): com.browntowndev.enclave.application.port.profile.ProfileExportIngestionPort

    @Binds
    @Singleton
    abstract fun bindConversationCorpusScorerPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.profile.ProfileCorpusScorerImpl,
    ): com.browntowndev.enclave.application.port.profile.ConversationCorpusScorerPort

    @Binds
    @Singleton
    abstract fun bindProfileAnalysisPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.profile.analysis.ProfileAnalysisManager,
    ): com.browntowndev.enclave.application.port.profile.ProfileAnalysisPort

    @Binds
    @Singleton
    abstract fun bindSyncOrchestrator(impl: SyncOrchestratorImpl): SyncOrchestrator

    @Binds
    @Singleton
    abstract fun bindUiSelectionRepository(impl: UiSelectionRepositoryImpl): UiSelectionPort

    @Binds
    @Singleton
    abstract fun bindUpdateMetadataPort(impl: GitHubLatestReleaseClient): UpdateMetadataPort

    @Binds
    @Singleton
    abstract fun bindUpdateCheckPreferencesPort(impl: DataStoreUpdateCheckPreferences): UpdateCheckPreferencesPort

    @Binds
    @Singleton
    abstract fun bindOptionalPackDecisionPort(impl: DataStoreOptionalPackDecisionStore): OptionalPackDecisionPort
}
