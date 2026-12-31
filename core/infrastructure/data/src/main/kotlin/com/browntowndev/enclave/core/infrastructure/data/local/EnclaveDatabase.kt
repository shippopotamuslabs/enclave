package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        ChatEntity::class,
        MessageEntity::class,
        MessageTranscriptSegmentEntity::class,
        ChatSummaryEntity::class,
        LocalModelEntity::class,
        LocalModelConfigurationEntity::class,
        ApiModelConfigurationEntity::class,
        ApiCredentialsEntity::class,
        DefaultModelEntity::class,
        WebSearchSourceEntity::class,
        MessageVisionAnalysisEntity::class,
        EmbeddingEntity::class,
        TtsProviderEntity::class,
        LiveVoiceProviderEntity::class,
        MemoriesEntity::class,
        MediaProviderEntity::class,
        LibraryFolderEntity::class,
        LibraryItemStateEntity::class,
        LibraryItemEntity::class,
        MessageFileEntity::class,
        UtilityModelEntity::class,
        MessageInferenceTelemetryEntity::class,
        MessageCommittedInferencePromptEntity::class,
        TelemetryEventEntity::class,
        ProfileCorpusConversationEntity::class,
        ProfileCorpusMessageEntity::class,
        ProfileFindingsEntity::class,
        ProfileAnalysisRunEntity::class,
        CacChatBindingEntity::class,
        ServerContentHashEntity::class,
    ],
    version = 18,
)
@TypeConverters(ModelTypeConverters::class)
// ENC-1433: RoomDatabase accessor list mirrors the registered DAO set for this schema.
@Suppress("TooManyFunctions")
abstract class EnclaveDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao

    abstract fun messageQueryDao(): com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao

    abstract fun messageCommandDao(): com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageCommandDao

    abstract fun messageSyncCommandDao(): com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageSyncCommandDao

    abstract fun chatSummaryDao(): ChatSummaryDao

    abstract fun localModelsDao(): LocalModelsDao

    abstract fun localModelConfigurationsDao(): LocalModelConfigurationsDao

    abstract fun apiModelConfigurationsDao(): ApiModelConfigurationsDao

    abstract fun apiCredentialsDao(): ApiCredentialsDao

    abstract fun defaultModelsDao(): DefaultModelsDao

    abstract fun webSearchSourceDao(): WebSearchSourceDao

    abstract fun messageVisionAnalysisDao(): MessageVisionAnalysisDao

    abstract fun embeddingDao(): EmbeddingDao

    abstract fun ttsProviderDao(): TtsProviderDao

    abstract fun liveVoiceProviderDao(): LiveVoiceProviderDao

    abstract fun memoriesDao(): MemoriesDao

    abstract fun mediaProviderDao(): MediaProviderDao

    abstract fun libraryFolderDao(): LibraryFolderDao

    abstract fun libraryItemDao(): LibraryItemDao

    abstract fun libraryItemMutationDao(): LibraryItemMutationDao

    abstract fun libraryItemSyncDao(): LibraryItemSyncDao

    abstract fun libraryItemStateDao(): LibraryItemStateDao


    abstract fun messageFileDao(): MessageFileDao

    abstract fun messageTranscriptSegmentDao(): MessageTranscriptSegmentDao

    abstract fun steerSegmentDao(): SteerSegmentDao

    abstract fun cleanupDao(): CleanupDao

    abstract fun utilityModelsDao(): UtilityModelsDao

    abstract fun messageInferenceTelemetryDao(): MessageInferenceTelemetryDao

    abstract fun firestoreSyncPlaceholderDao(): FirestoreSyncPlaceholderDao

    abstract fun messageCommittedInferencePromptDao(): MessageCommittedInferencePromptDao

    abstract fun telemetryEventDao(): TelemetryEventDao

    abstract fun profileCorpusDao(): ProfileCorpusDao

    abstract fun profileFindingsDao(): ProfileFindingsDao

    abstract fun profileAnalysisRunDao(): ProfileAnalysisRunDao

    abstract fun cacChatBindingDao(): CacChatBindingDao

    abstract fun serverContentHashDao(): ServerContentHashDao
}
