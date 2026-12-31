package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.SteerSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageCommandDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Chat and message DAO providers. Moved unchanged from DataModule (ENC-797).
 * Per-message inference metadata DAOs live in [DataMessageInferenceDaoModule];
 * chat-sync DAOs live in [DataChatSyncDaoModule]; the CAC chat-binding DAO
 * provider lives in [DataCacRepositoryModule].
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
    fun provideSteerSegmentDao(database: EnclaveDatabase): SteerSegmentDao = database.steerSegmentDao()

    @Provides
    fun provideMessageFileDao(database: EnclaveDatabase): MessageFileDao = database.messageFileDao()

    @Provides
    fun provideChatSummaryDao(database: EnclaveDatabase): ChatSummaryDao = database.chatSummaryDao()


    @Provides
    fun provideTelemetryEventDao(database: EnclaveDatabase): TelemetryEventDao = database.telemetryEventDao()
}
