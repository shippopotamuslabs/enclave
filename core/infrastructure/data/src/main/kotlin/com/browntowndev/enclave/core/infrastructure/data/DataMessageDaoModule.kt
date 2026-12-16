package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.FirestoreSyncPlaceholderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageCommandDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingMessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Chat and message DAO providers. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
object DataMessageDaoModule {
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
}
