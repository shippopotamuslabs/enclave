package com.browntowndev.enclave.core.infrastructure.data

import android.app.NotificationManager
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.work.WorkManager
import com.browntowndev.enclave.application.port.auth.AuthManager
import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacConnectionTesterPort
import com.browntowndev.enclave.application.port.cac.CacIdleSessionSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacPendingStopSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.device.SnapdragonTierPort
import com.browntowndev.enclave.application.port.download.DownloadProgressParserPort
import com.browntowndev.enclave.application.port.download.DownloadSpeedTrackerPort
import com.browntowndev.enclave.application.port.download.DownloadWorkObserverPort
import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.application.port.download.HashingPort
import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
import com.browntowndev.enclave.application.port.download.ModelUrlProviderPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationStorePort
import com.browntowndev.enclave.application.port.inference.PipelineStateSerializer
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.media.AudioPlayerPort
import com.browntowndev.enclave.application.port.media.ImageAttachmentStoragePort
import com.browntowndev.enclave.application.port.media.MediaToolDefinitionFactoryPort
import com.browntowndev.enclave.application.port.media.SaveBinaryToDownloadsPort
import com.browntowndev.enclave.application.port.media.ShareMediaPort
import com.browntowndev.enclave.application.port.media.StreamingAudioPlayerPort
import com.browntowndev.enclave.application.port.media.VoiceChatAudioRoutePort
import com.browntowndev.enclave.application.port.profile.ProfileAnalysisRunnerPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.InferenceTelemetryPort
import com.browntowndev.enclave.application.port.repository.LiveVoiceProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.MediaProviderPort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.MessageFileCloudSyncPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import com.browntowndev.enclave.application.port.repository.ModelConfigProvider
import com.browntowndev.enclave.application.port.repository.PipelineStatePort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.repository.StudioMediaCloudSyncPort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.repository.SyncOrchestrator
import com.browntowndev.enclave.application.port.repository.ThemePreferencesPort
import com.browntowndev.enclave.application.port.repository.TransactionProvider
import com.browntowndev.enclave.application.port.repository.TtsProviderPort
import com.browntowndev.enclave.application.port.repository.UiSelectionPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.application.port.repository.UtilityModelPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProvider
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import com.browntowndev.enclave.application.port.update.UpdateCheckPreferencesPort
import com.browntowndev.enclave.application.port.update.UpdateMetadataPort
import com.browntowndev.enclave.application.services.cac.CacSessionLifecycleService
import com.browntowndev.enclave.core.infrastructure.data.auth.FirebaseGoogleAuthManager
import com.browntowndev.enclave.core.infrastructure.data.cac.CacChatBindingStore
import com.browntowndev.enclave.core.infrastructure.data.cac.CacConnectionTesterPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.CacSessionPortImpl
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacIdleSessionScheduler
import com.browntowndev.enclave.core.infrastructure.data.cac.WorkManagerCacPendingStopScheduler
import com.browntowndev.enclave.core.infrastructure.data.device.AndroidDeviceMemoryProbePort
import com.browntowndev.enclave.core.infrastructure.data.device.SnapdragonTierPortImpl
import com.browntowndev.enclave.core.infrastructure.data.download.AndroidExternalFilesDirectory
import com.browntowndev.enclave.core.infrastructure.data.download.DataStoreOptionalPackDecisionStore
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadNotificationManager
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadProgressParserAdapter
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadProgressTracker
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionManager
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionState
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSpeedTracker
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadWorkObserverAdapter
import com.browntowndev.enclave.core.infrastructure.data.download.HashingService
import com.browntowndev.enclave.core.infrastructure.data.download.ModelConfigFetcherImpl
import com.browntowndev.enclave.core.infrastructure.data.download.ModelDownloadOrchestratorImpl
import com.browntowndev.enclave.core.infrastructure.data.download.ModelFileIntegrityVerifierImpl
import com.browntowndev.enclave.core.infrastructure.data.download.ModelFileScanner
import com.browntowndev.enclave.core.infrastructure.data.download.ModelPackVerifierImpl
import com.browntowndev.enclave.core.infrastructure.data.download.Sd15QnnPackInstaller
import com.browntowndev.enclave.core.infrastructure.data.download.UtilityModelFileResolver
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DynamicModelUrlProvider
import com.browntowndev.enclave.core.infrastructure.data.download.remote.FirebaseGemmaModelDownloadUrlResolver
import com.browntowndev.enclave.core.infrastructure.data.download.remote.HttpFileDownloader
import com.browntowndev.enclave.core.infrastructure.data.entitlement.FirebaseEntitlementPort
import com.browntowndev.enclave.core.infrastructure.data.inference.MiniLMEmbeddingEngine
import com.browntowndev.enclave.core.infrastructure.data.inference.RoomCommittedInferencePromptStore
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabaseMigrations
import com.browntowndev.enclave.core.infrastructure.data.local.FirestoreSyncPlaceholderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.local.SQLiteVecInstaller
import com.browntowndev.enclave.core.infrastructure.data.local.StudioAlbumDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageCommandDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioCapture
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioPlayer
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidAudioRecordFactory
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidSaveBinaryToDownloadsAdapter
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidShareMediaAdapter
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidStreamingAudioPlayer
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidVoiceChatAudioRoute
import com.browntowndev.enclave.core.infrastructure.data.media.AudioRecordFactory
import com.browntowndev.enclave.core.infrastructure.data.media.CachedImageAttachmentStorage
import com.browntowndev.enclave.core.infrastructure.data.profile.analysis.ProfileAnalysisOrchestrator
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreDataSource
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseAuthIdTokenProvider
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenCache
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.OtelTelemetryEmitter
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.TelemetryOtelEmitter
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.TelemetryOtlpClient
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.TelemetryOtlpClientImpl
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.TelemetryUploadAdapter
import com.browntowndev.enclave.core.infrastructure.data.repository.ActiveModelProviderImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.AllowedExtractUrlStore
import com.browntowndev.enclave.core.infrastructure.data.repository.ApiModelRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.ChatRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.CompositeToolExecutor
import com.browntowndev.enclave.core.infrastructure.data.repository.DataStoreThemePreferencesRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.DefaultModelRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.DeviceEnvironmentRepository
import com.browntowndev.enclave.core.infrastructure.data.repository.ExtractedUrlTracker
import com.browntowndev.enclave.core.infrastructure.data.repository.InferenceTelemetryRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LiveVoiceProviderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LocalModelRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MediaProviderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MediaToolDefinitionFactoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MemoriesRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MessageRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.ModelConfigProviderImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.OutboundToolConfirmationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.repository.PipelineStateRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.PipelineStateSerializerImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.RoomTransactionProvider
import com.browntowndev.enclave.core.infrastructure.data.repository.SettingsRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.StudioRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.TelemetryEventRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.ToolExecutionEventBus
import com.browntowndev.enclave.core.infrastructure.data.repository.TtsProviderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.UiSelectionRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.UtilityModelRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyProviderImpl
import com.browntowndev.enclave.core.infrastructure.data.security.CacCredentialPortImpl
import com.browntowndev.enclave.core.infrastructure.data.security.CryptoAtRestEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingMessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.LocalVaultMetadataStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationEnqueueAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationStoreAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.FirebaseCloudStorageAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.MessageFileCloudSyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.StudioMediaCloudSyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncOrchestratorImpl
import com.browntowndev.enclave.core.infrastructure.data.sync.TelemetryUploadScheduler
import com.browntowndev.enclave.core.infrastructure.data.telemetry.AutomaticErrorTrackingGateImpl
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodecPortImpl
import com.browntowndev.enclave.core.infrastructure.data.toolsearch.ToolSearchResolverImpl
import com.browntowndev.enclave.core.infrastructure.data.update.DataStoreUpdateCheckPreferences
import com.browntowndev.enclave.core.infrastructure.data.update.GitHubLatestReleaseClient
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
import com.browntowndev.enclave.domain.qualifier.DownloadHttpClient
import com.browntowndev.enclave.domain.qualifier.PipelineDataStore
import com.browntowndev.enclave.domain.qualifier.StudioActiveGenerationDataStore
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")
private val Context.pipelineDataStore: DataStore<Preferences> by preferencesDataStore(name = "pipeline_state")
private val Context.studioActiveGenerationDataStore: DataStore<Preferences> by preferencesDataStore(name = "studio_active_generation")

@Module
@InstallIn(SingletonComponent::class)
@Suppress("TooManyFunctions")
object DataModule {
    @Provides
    @Singleton
    // SpreadOperator: one-time DI registration; the array copy cost is irrelevant here.
    @Suppress("SpreadOperator")
    fun provideEnclaveDatabase(
        @ApplicationContext context: Context,
        // Internal (logcat) port, not the telemetry adapter: TelemetryEventRepositoryImpl
        // depends on this database's DAOs, and the telemetry LoggingPort adapter depends on
        // that repository's use case — the unqualified port would close a Dagger cycle.
        @InternalTelemetryLogging loggingPort: LocalLoggingPort,
    ): EnclaveDatabase =
        Room
            .databaseBuilder(
                context,
                EnclaveDatabase::class.java,
                "enclave.db",
            ).also { builder -> EnclaveDatabaseMigrations.ALL_MIGRATIONS.forEach { builder.addMigrations(it) } }
            // ENC-649: no destructive fallback in production. Every prior
            // schema version has an explicit migration, so a missing or
            // downgrade path fails fast with Room's exception instead of
            // silently wiping the user's database.
            .openHelperFactory(SQLiteVecInstaller.createOpenHelperFactory(context))
            .addCallback(
                object : RoomDatabase.Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        SQLiteVecInstaller.createEmbeddingTable(db)
                        SQLiteVecInstaller.createMemoryEmbeddingTable(db)
                        SQLiteVecInstaller.createArtifactBlockEmbeddingTable(db)
                    }

                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        SQLiteVecInstaller.createEmbeddingTable(db)
                        SQLiteVecInstaller.createMemoryEmbeddingTable(db)
                        SQLiteVecInstaller.createArtifactBlockEmbeddingTable(db)
                        SQLiteVecInstaller.pruneOrphanedEmbeddings(db, loggingPort)
                    }
                },
            ).build()

    @Provides
    fun provideChatDao(database: EnclaveDatabase): ChatDao = database.chatDao()

    @Provides
    fun provideMessageQueryDao(database: EnclaveDatabase): MessageQueryDao = database.messageQueryDao()

    @Provides
    fun provideMessageCommandDao(database: EnclaveDatabase): MessageCommandDao = database.messageCommandDao()

    @Provides
    fun provideMessageSyncCommandDao(
        database: EnclaveDatabase,
    ): com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageSyncCommandDao = database.messageSyncCommandDao()

    @Provides
    fun provideMessageTranscriptSegmentDao(database: EnclaveDatabase): MessageTranscriptSegmentDao = database.messageTranscriptSegmentDao()

    @Provides
    fun provideMessageFileDao(database: EnclaveDatabase): MessageFileDao = database.messageFileDao()

    @Provides
    fun provideChatSummaryDao(database: EnclaveDatabase): ChatSummaryDao = database.chatSummaryDao()

    @Provides
    fun provideWebSearchSourceDao(database: EnclaveDatabase): WebSearchSourceDao = database.webSearchSourceDao()

    @Provides
    fun provideFirestoreSyncPlaceholderDao(database: EnclaveDatabase): FirestoreSyncPlaceholderDao = database.firestoreSyncPlaceholderDao()

    @Provides
    fun provideMessageVisionAnalysisDao(database: EnclaveDatabase): MessageVisionAnalysisDao = database.messageVisionAnalysisDao()

    @Provides
    fun provideMessageInferenceTelemetryDao(database: EnclaveDatabase): MessageInferenceTelemetryDao =
        database.messageInferenceTelemetryDao()

    @Provides
    fun provideTelemetryEventDao(database: EnclaveDatabase): TelemetryEventDao = database.telemetryEventDao()

    @Provides
    @Singleton
    fun provideFirebaseIdTokenProvider(firebaseAuth: FirebaseAuth): FirebaseIdTokenProvider = FirebaseAuthIdTokenProvider(firebaseAuth)

    @Provides
    @Singleton
    fun provideFirebaseIdTokenCache(
        firebaseAuth: FirebaseAuth,
        idTokenProvider: FirebaseIdTokenProvider,
        @InternalTelemetryLogging loggingPort: LocalLoggingPort,
    ): FirebaseIdTokenCache = FirebaseIdTokenCache(idTokenProvider, loggingPort).also { it.start(firebaseAuth) }

    @Provides
    @Singleton
    fun provideTelemetryOtelEmitter(
        tokenCache: FirebaseIdTokenCache,
        @InternalTelemetryLogging loggingPort: LocalLoggingPort,
        correlationProvider: TelemetryCorrelationProvider,
    ): TelemetryOtelEmitter = OtelTelemetryEmitter(tokenCache, loggingPort, correlationProvider)

    @Provides
    @Singleton
    fun provideTelemetryOtlpClient(emitter: TelemetryOtelEmitter): TelemetryOtlpClient = TelemetryOtlpClientImpl(emitter)

    @Provides
    @Singleton
    fun provideCloudStoragePort(adapter: FirebaseCloudStorageAdapter): CloudStoragePort = adapter

    @Provides
    @Singleton
    fun provideStudioMediaCloudSyncPort(adapter: StudioMediaCloudSyncAdapter): StudioMediaCloudSyncPort = adapter

    @Provides
    @Singleton
    fun provideMessageFileCloudSyncPort(adapter: MessageFileCloudSyncAdapter): MessageFileCloudSyncPort = adapter

    @Provides
    @Singleton
    fun provideEmbeddingRegenerationStorePort(adapter: EmbeddingRegenerationStoreAdapter): EmbeddingRegenerationStorePort = adapter

    @Provides
    @Singleton
    fun provideEmbeddingRegenerationEnqueuePort(adapter: EmbeddingRegenerationEnqueueAdapter): EmbeddingRegenerationEnqueuePort = adapter

    @Provides
    @Singleton
    fun provideProfileAnalysisRunnerPort(
        orchestrator: com.browntowndev.enclave.core.infrastructure.data.profile.analysis.ProfileAnalysisOrchestrator,
    ): ProfileAnalysisRunnerPort = orchestrator

    @Provides
    @Singleton
    fun provideTelemetryUploadPort(adapter: TelemetryUploadAdapter): TelemetryUploadPort = adapter

    // Reflection-only helper for TEL-036; Hilt binding lives in AppBindingModule (TEL-055).
    fun provideTelemetryEventPort(impl: TelemetryEventRepositoryImpl): TelemetryEventPort = impl

    @Provides
    fun provideLocalModelsDao(database: EnclaveDatabase): LocalModelsDao = database.localModelsDao()

    @Provides
    fun provideUtilityModelsDao(database: EnclaveDatabase): UtilityModelsDao = database.utilityModelsDao()

    @Provides
    fun provideLocalModelConfigurationsDao(database: EnclaveDatabase): LocalModelConfigurationsDao = database.localModelConfigurationsDao()

    @Provides
    fun provideApiModelConfigurationsDao(database: EnclaveDatabase): ApiModelConfigurationsDao = database.apiModelConfigurationsDao()

    @Provides
    fun provideMemoriesDao(database: EnclaveDatabase): MemoriesDao = database.memoriesDao()

    @Provides
    fun provideApiCredentialsDao(database: EnclaveDatabase): ApiCredentialsDao = database.apiCredentialsDao()

    @Provides
    fun provideDefaultModelsDao(database: EnclaveDatabase): DefaultModelsDao = database.defaultModelsDao()

    @Provides
    fun provideEmbeddingDao(database: EnclaveDatabase): EmbeddingDao = database.embeddingDao()

    @Provides
    fun provideTtsProviderDao(database: EnclaveDatabase): TtsProviderDao = database.ttsProviderDao()

    @Provides
    fun provideLiveVoiceProviderDao(database: EnclaveDatabase): LiveVoiceProviderDao = database.liveVoiceProviderDao()

    @Provides
    fun provideMediaProviderDao(database: EnclaveDatabase): MediaProviderDao = database.mediaProviderDao()

    @Provides
    fun provideStudioMediaDao(database: EnclaveDatabase): StudioMediaDao = database.studioMediaDao()

    @Provides
    fun provideStudioAlbumDao(database: EnclaveDatabase): StudioAlbumDao = database.studioAlbumDao()

    @Provides
    fun provideDocumentDao(database: EnclaveDatabase): DocumentDao = database.documentDao()

    @Provides
    fun provideCleanupDao(database: EnclaveDatabase): CleanupDao = database.cleanupDao()

    @Provides
    fun provideCacChatBindingDao(database: EnclaveDatabase): CacChatBindingDao = database.cacChatBindingDao()

    @Provides
    fun provideMessageCommittedInferencePromptDao(
        database: EnclaveDatabase,
        healer: SensitivePersistenceSelfHealer,
        readRepairApplier: SensitiveRoomRepairSink,
    ): MessageCommittedInferencePromptDao =
        EncryptingMessageCommittedInferencePromptDao(
            database.messageCommittedInferencePromptDao(),
            healer,
            readRepairApplier,
        )

    @Provides
    fun provideProfileCorpusDao(
        database: EnclaveDatabase,
        healer: SensitivePersistenceSelfHealer,
        readRepairApplier: SensitiveRoomRepairSink,
    ): ProfileCorpusDao = EncryptingProfileCorpusDao(database.profileCorpusDao(), healer, readRepairApplier)

    @Provides
    fun provideProfileFindingsDao(
        database: EnclaveDatabase,
        healer: SensitivePersistenceSelfHealer,
        readRepairApplier: SensitiveRoomRepairSink,
    ): ProfileFindingsDao = EncryptingProfileFindingsDao(database.profileFindingsDao(), healer, readRepairApplier)

    @Provides
    fun provideProfileAnalysisRunDao(database: EnclaveDatabase): ProfileAnalysisRunDao = database.profileAnalysisRunDao()

    @Provides
    @Singleton
    fun provideDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.dataStore

    @Provides
    @Singleton
    @PipelineDataStore
    fun providePipelineDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.pipelineDataStore

    @Provides
    @Singleton
    @StudioActiveGenerationDataStore
    fun provideStudioActiveGenerationDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.studioActiveGenerationDataStore

    @Provides
    @Singleton
    fun provideWorkManager(
        @ApplicationContext context: Context,
    ): WorkManager = WorkManager.getInstance(context)

    // ENC-212: every Firebase handle goes through FirebaseAvailability first so a
    // dark build (no google-services.json) constructs signed-out/no-op handles
    // instead of throwing IllegalStateException during Hilt graph construction.
    @Provides
    @Singleton
    fun provideFirebaseAuth(
        @ApplicationContext context: Context,
    ): FirebaseAuth {
        FirebaseAvailability.ensureFirebaseApp(context)
        return FirebaseAuth.getInstance()
    }

    @Provides
    fun provideFirebaseFirestore(
        @ApplicationContext context: Context,
    ): FirebaseFirestore {
        FirebaseAvailability.ensureFirebaseApp(context)
        return FirebaseFirestore.getInstance()
    }

    @Provides
    @Singleton
    fun provideFirebaseFunctions(
        @ApplicationContext context: Context,
    ): FirebaseFunctions {
        FirebaseAvailability.ensureFirebaseApp(context)
        return FirebaseFunctions
            .getInstance("us-central1")
    }

    @Provides
    @Singleton
    fun provideFirebaseStorage(
        @ApplicationContext context: Context,
    ): com.google.firebase.storage.FirebaseStorage {
        FirebaseAvailability.ensureFirebaseApp(context)
        return com.google.firebase.storage.FirebaseStorage
            .getInstance()
    }

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @Singleton
    fun provideUserIdProvider(firebaseAuth: FirebaseAuth): () -> String? =
        {
            firebaseAuth.currentUser?.uid
        }

    @Provides
    @Singleton
    fun provideCredentialManager(
        @ApplicationContext context: Context,
    ): CredentialManager = CredentialManager.create(context)

    @Provides
    @Singleton
    fun provideNotificationManager(
        @ApplicationContext context: Context,
    ): DownloadNotificationManager {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return DownloadNotificationManager(context, notificationManager)
    }

    @Provides
    @Singleton
    fun provideSystemClock(): Clock = SystemClock()

    @Provides
    @Singleton
    fun provideJavaTimeClock(): java.time.Clock = java.time.Clock.systemDefaultZone()

    @Provides
    @Singleton
    fun provideZoneId(): java.time.ZoneId = java.time.ZoneId.systemDefault()

    @Provides
    @Singleton
    fun provideDownloadSpeedTracker(clock: Clock): DownloadSpeedTrackerPort = DownloadSpeedTracker(clock)

    @Provides
    @Singleton
    fun provideDownloadProgressTracker(speedTracker: DownloadSpeedTrackerPort): DownloadProgressTracker =
        DownloadProgressTracker(speedTracker)

    @Provides
    @Singleton
    fun provideHashingService(): HashingPort = HashingService()

    @Provides
    @Singleton
    fun provideHttpFileDownloader(
        @DownloadHttpClient okHttpClient: OkHttpClient,
        logger: LoggingPort,
    ): FileDownloaderPort = HttpFileDownloader(okHttpClient, logger)

    @Provides
    @Singleton
    fun provideModelUrlProvider(functions: FirebaseFunctions): ModelUrlProviderPort =
        // The FirebaseFunctions handle is dark-build safe (its own provider installs the
        // placeholder app first), and the resolver only holds the reference:
        // construction never touches the network, so provider construction cannot crash.
        DynamicModelUrlProvider(FirebaseGemmaModelDownloadUrlResolver(functions))

    @Provides
    @Singleton
    fun provideEmbeddingEngine(engine: MiniLMEmbeddingEngine): EmbeddingEnginePort = engine

    @Provides
    @Singleton
    fun provideSensitiveFieldCatalog(): SensitiveFieldCatalog = StaticSensitiveFieldCatalog()

    @Provides
    @Singleton
    internal fun provideSearchToolSettingsSyncQueue(
        dataStore: DataStore<Preferences>,
        @ApplicationScope externalScope: CoroutineScope,
        userIdProvider: () -> String?,
    ): com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue =
        com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue(
            dataStore = dataStore,
            syncScope = externalScope,
            userIdProvider = userIdProvider,
        )
}

@Module
@InstallIn(SingletonComponent::class)
@Suppress("TooManyFunctions")
abstract class DataRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindAuthManager(impl: FirebaseGoogleAuthManager): AuthManager

    @Binds
    @Singleton
    abstract fun bindCloudSyncPort(impl: FirestoreDataSource): CloudSyncPort

    @Binds
    @Singleton
    abstract fun bindAutomaticErrorTrackingGate(impl: AutomaticErrorTrackingGateImpl): AutomaticErrorTrackingGate

    @Binds
    @Singleton
    abstract fun bindTelemetryUploadSchedulerPort(impl: TelemetryUploadScheduler): TelemetryUploadSchedulerPort

    @Binds
    @Singleton
    abstract fun bindEntitlementPort(impl: FirebaseEntitlementPort): EntitlementPort

    @Binds
    @Singleton
    abstract fun bindBiometricPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.security.AndroidBiometricManager,
    ): com.browntowndev.enclave.application.port.security.BiometricPort

    @Binds
    @Singleton
    abstract fun bindBiometricCipherPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.security.AndroidBiometricManager,
    ): com.browntowndev.enclave.application.port.security.BiometricCipherPort

    @Binds
    @Singleton
    abstract fun bindCleanupRepository(
        impl: com.browntowndev.enclave.core.infrastructure.data.repository.CleanupRepositoryImpl,
    ): com.browntowndev.enclave.application.port.repository.CleanupPort

    @Binds
    @Singleton
    abstract fun bindChatRepository(impl: ChatRepositoryImpl): ChatPort

    @Binds
    @Singleton
    abstract fun bindInferenceTelemetryRepository(impl: InferenceTelemetryRepositoryImpl): InferenceTelemetryPort

    @Binds
    @Singleton
    abstract fun bindMessageRepository(impl: MessageRepositoryImpl): MessagePort

    @Binds
    @Singleton
    abstract fun bindMemoriesRepository(impl: MemoriesRepositoryImpl): MemoriesPort

    @Binds
    @Singleton
    abstract fun bindExtractedUrlTracker(impl: ExtractedUrlTracker): ExtractedUrlTrackerPort

    @Binds
    @Singleton
    abstract fun bindAllowedExtractUrlStore(
        impl: AllowedExtractUrlStore,
    ): com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort

    @Binds
    @Singleton
    abstract fun bindOutboundToolConfirmationPort(
        impl: OutboundToolConfirmationCoordinator,
    ): com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort

    @Binds
    @Singleton
    abstract fun bindModelFileIntegrityVerifier(
        impl: ModelFileIntegrityVerifierImpl,
    ): com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort

    @Binds
    @Singleton
    abstract fun bindDeviceEnvironmentRepository(impl: DeviceEnvironmentRepository): DeviceEnvironmentPort

    @Binds
    @Singleton
    abstract fun bindImageAttachmentStorage(impl: CachedImageAttachmentStorage): ImageAttachmentStoragePort

    @Binds
    @Singleton
    abstract fun bindFileAttachmentPort(
        impl: com.browntowndev.enclave.core.infrastructure.data.media.AndroidFileAttachmentPort,
    ): com.browntowndev.enclave.application.port.media.FileAttachmentPort

    @Binds
    @Singleton
    abstract fun bindAudioCapture(impl: AndroidAudioCapture): AudioCapturePort

    @Binds
    @Singleton
    abstract fun bindAudioPlayer(impl: AndroidAudioPlayer): AudioPlayerPort

    @Binds
    @Singleton
    abstract fun bindStreamingAudioPlayer(impl: AndroidStreamingAudioPlayer): StreamingAudioPlayerPort

    @Binds
    @Singleton
    abstract fun bindVoiceChatAudioRoute(impl: AndroidVoiceChatAudioRoute): VoiceChatAudioRoutePort

    @Binds
    @Singleton
    abstract fun bindAudioRecordFactory(impl: AndroidAudioRecordFactory): AudioRecordFactory

    @Binds
    @Singleton
    abstract fun bindModelRegistry(impl: LocalModelRepositoryImpl): LocalModelPort

    @Binds
    @Singleton
    abstract fun bindUtilityModelRepository(impl: UtilityModelRepositoryImpl): UtilityModelPort

    @Binds
    @Singleton
    abstract fun bindModelConfigProvider(impl: ModelConfigProviderImpl): ModelConfigProvider

    @Binds
    @Singleton
    abstract fun bindActiveModelProvider(impl: ActiveModelProviderImpl): ActiveModelProviderPort

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsPort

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
