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
import com.browntowndev.enclave.application.port.download.DownloadSpeedTrackerPort
import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.application.port.download.ModelUrlProviderPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.application.qualifier.DownloadHttpClient
import com.browntowndev.enclave.application.qualifier.PipelineDataStore
import com.browntowndev.enclave.application.qualifier.StudioActiveGenerationDataStore
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadNotificationManager
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadProgressTracker
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadSpeedTracker
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DynamicModelUrlProvider
import com.browntowndev.enclave.core.infrastructure.data.download.remote.FirebaseGemmaModelDownloadUrlResolver
import com.browntowndev.enclave.core.infrastructure.data.download.remote.HttpFileDownloader
import com.browntowndev.enclave.core.infrastructure.data.inference.MiniLMEmbeddingEngine
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabaseMigrations
import com.browntowndev.enclave.core.infrastructure.data.local.SQLiteVecInstaller
import com.browntowndev.enclave.core.infrastructure.data.repository.TelemetryEventRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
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
    fun provideFirebaseRemoteConfig(
        @ApplicationContext context: Context,
    ): FirebaseRemoteConfig {
        FirebaseAvailability.ensureFirebaseApp(context)
        return FirebaseRemoteConfig.getInstance()
    }

    @Provides
    @Singleton
    fun provideProvidedModelsRemoteConfig(
        remoteConfig: FirebaseRemoteConfig,
    ): com.browntowndev.enclave.core.infrastructure.data.repository.ProvidedModelsRemoteConfig =
        com.browntowndev.enclave.core.infrastructure.data.repository.FirebaseProvidedModelsRemoteConfig(remoteConfig)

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

    // Reflection-only helper for TEL-036; Hilt binding lives in AppBindingModule (TEL-055).
    fun provideTelemetryEventPort(impl: TelemetryEventRepositoryImpl): TelemetryEventPort = impl
}
