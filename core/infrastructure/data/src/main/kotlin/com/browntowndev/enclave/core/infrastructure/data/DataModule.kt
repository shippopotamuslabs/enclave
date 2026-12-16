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
import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.download.DownloadSpeedTrackerPort
import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.application.port.download.HashingPort
import com.browntowndev.enclave.application.port.download.ModelUrlProviderPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationStorePort
import com.browntowndev.enclave.application.port.profile.ProfileAnalysisRunnerPort
import com.browntowndev.enclave.application.port.repository.MessageFileCloudSyncPort
import com.browntowndev.enclave.application.port.repository.StudioMediaCloudSyncPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadNotificationManager
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadProgressTracker
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSpeedTracker
import com.browntowndev.enclave.core.infrastructure.data.download.HashingService
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DynamicModelUrlProvider
import com.browntowndev.enclave.core.infrastructure.data.download.remote.FirebaseGemmaModelDownloadUrlResolver
import com.browntowndev.enclave.core.infrastructure.data.download.remote.HttpFileDownloader
import com.browntowndev.enclave.core.infrastructure.data.inference.MiniLMEmbeddingEngine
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
import com.browntowndev.enclave.core.infrastructure.data.profile.analysis.ProfileAnalysisOrchestrator
import com.browntowndev.enclave.core.infrastructure.data.repository.TelemetryEventRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingMessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationEnqueueAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationStoreAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.FirebaseCloudStorageAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.MessageFileCloudSyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.StudioMediaCloudSyncAdapter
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
