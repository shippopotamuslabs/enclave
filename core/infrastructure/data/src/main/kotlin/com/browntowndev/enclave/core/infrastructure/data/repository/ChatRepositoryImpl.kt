package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.MessagePersistenceMapper
import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.chat.toDomain
import com.browntowndev.enclave.core.infrastructure.data.mapper.chat.toEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toDomain
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.infrastructure.data.security.PersistenceBoundary
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldRef
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.ThinkingData
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapLatest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
@Suppress("TooManyFunctions")
class ChatRepositoryImpl
    // ENC-943 (LongParameterList, 12 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val syncTrigger: CloudSyncTrigger,
        private val chatDao: ChatDao,
        private val messageDao: MessageDao,
        private val messageTranscriptSegmentDao: MessageTranscriptSegmentDao,
        private val webSearchSourceDao: WebSearchSourceDao,
        private val documentDao: DocumentDao,
        private val transactionProvider: com.browntowndev.enclave.application.port.repository.TransactionProviderPort,
        private val cleanupDao: CleanupDao,
        private val messageInferenceTelemetryDao: MessageInferenceTelemetryDao,
        private val messageFileDao: MessageFileDao,
        private val healer: SensitivePersistenceSelfHealer,
        private val readRepairApplier: SensitiveRoomReadRepairApplier,
    ) : ChatPort {
        private val readDelegate =
            ChatRepositoryImplReadDelegate(
                messageDao = messageDao,
                messageTranscriptSegmentDao = messageTranscriptSegmentDao,
                webSearchSourceDao = webSearchSourceDao,
                documentDao = documentDao,
                healer = healer,
                readRepairApplier = readRepairApplier,
            )

        private val delegate = ChatRepositoryImplDelegate(messageDao = messageDao, healer = healer, triggerSync = { triggerSync() })
        private val persistDelegate =
            ChatRepositoryImplPersistDelegate(
                messageDao = messageDao,
                messageTranscriptSegmentDao = messageTranscriptSegmentDao,
                webSearchSourceDao = webSearchSourceDao,
                documentDao = documentDao,
                transactionProvider = transactionProvider,
                messageInferenceTelemetryDao = messageInferenceTelemetryDao,
                healer = healer,
                triggerSync = { triggerSync() },
            )

        private fun triggerSync() = syncTrigger.trigger()

        override fun getAllChats(): Flow<List<Chat>> =
            chatDao.getAllChats().mapLatest { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs).toDomain() }
                readRepairApplier.apply(repairs)
                out
            }

        override suspend fun togglePinStatus(chatId: ChatId) {
            val rowsAffected = chatDao.updatePinStatus(chatId)
            require(rowsAffected > 0) { "Chat not found with id: $chatId" }
            triggerSync()
        }

        override fun getMessagesForChat(chatId: ChatId): Flow<List<Message>> = readDelegate.getMessagesForChat(chatId)

        override suspend fun updateMessageState(
            messageId: MessageId,
            messageState: MessageState,
        ) {
            delegate.updateMessageState(messageId, messageState)
        }

        override suspend fun updateMessageContent(
            messageId: MessageId,
            content: String,
        ) {
            delegate.updateMessageContent(messageId, content)
        }

        override suspend fun appendMessageContent(
            messageId: MessageId,
            content: String,
        ) {
            delegate.appendMessageContent(messageId, content)
        }

        override suspend fun setThinkingStartTime(messageId: MessageId) {
            delegate.setThinkingStartTime(messageId)
        }

        override suspend fun setThinkingEndTime(messageId: MessageId) {
            delegate.setThinkingEndTime(messageId)
        }

        override suspend fun appendThinkingRaw(
            messageId: MessageId,
            thinkingText: String,
        ) {
            delegate.appendThinkingRaw(messageId, thinkingText)
        }

        override suspend fun clearThinking(messageId: MessageId) {
            delegate.clearThinking(messageId)
        }

        override suspend fun updateMessageModelType(
            messageId: MessageId,
            modelType: ModelType,
        ) {
            delegate.updateMessageModelType(messageId, modelType)
        }

        override suspend fun createAssistantMessage(
            chatId: ChatId,
            userMessageId: MessageId,
            modelType: ModelType,
            pipelineStep: PipelineStep?,
        ): MessageId = delegate.createAssistantMessage(chatId, userMessageId, modelType, pipelineStep)

        override suspend fun createChat(
            chat: Chat,
            scheduleCloudSync: Boolean,
        ): ChatId {
            val entity = SensitiveEntityFieldEncryptors.encrypt(chat.toEntity(), healer)
            chatDao.upsert(entity)
            if (scheduleCloudSync) {
                triggerSync()
            }
            return entity.id
        }

        override suspend fun saveAssistantMessage(
            messageId: MessageId,
            content: String,
            thinkingData: ThinkingData?,
        ) {
            persistDelegate.saveAssistantMessage(messageId, content, thinkingData)
        }

        override suspend fun persistWebSearchSources(
            messageId: MessageId,
            sources: List<WebSearchSource>,
        ) {
            persistDelegate.persistWebSearchSources(messageId, sources)
        }

        /**
         * Persists all message data atomically in a single transaction.
         * Updates model type, thinking timestamps, thinking content, content, pipeline step, and state.
         */
        override suspend fun persistAllMessageData(
            messageId: MessageId,
            modelType: ModelType,
            thinkingStartTime: Long,
            thinkingEndTime: Long,
            thinkingDuration: Int?,
            thinkingRaw: String?,
            content: String,
            messageState: MessageState,
            pipelineStep: PipelineStep?,
            webSearchSources: List<WebSearchSource>,
            artifacts: List<com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest>,
            generatedMediaUris: List<String>,
            generatedMediaAssetIds: List<String>,
            generatedMediaTypes: List<String>,
            generatedMediaPrompts: List<String>,
            transcriptSegments: List<MessageTranscriptSegment>,
            telemetry: List<com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry>,
        ) {
            persistDelegate.persistAllMessageData(
                PersistAllMessageDataParams(
                    messageId = messageId,
                    modelType = modelType,
                    thinkingStartTime = thinkingStartTime,
                    thinkingEndTime = thinkingEndTime,
                    thinkingDuration = thinkingDuration,
                    thinkingRaw = thinkingRaw,
                    content = content,
                    messageState = messageState,
                    pipelineStep = pipelineStep,
                    webSearchSources = webSearchSources,
                    artifacts = artifacts,
                    generatedMediaUris = generatedMediaUris,
                    generatedMediaAssetIds = generatedMediaAssetIds,
                    generatedMediaTypes = generatedMediaTypes,
                    generatedMediaPrompts = generatedMediaPrompts,
                    transcriptSegments = transcriptSegments,
                    telemetry = telemetry,
                ),
            )
        }

        /**
         * Persists a whole turn's terminal batch in one transaction. Field
         * mapping and content sanitization stay owned by
         * [MessagePersistenceMapper] in `:core:application`.
         */
        override suspend fun persistTurnMessages(messages: List<MessageSnapshot>) {
            persistDelegate.persistTurnMessages(
                messages.map { snapshot ->
                    val request = MessagePersistenceMapper.fromSnapshot(snapshot)
                    PersistAllMessageDataParams(
                        messageId = request.messageId,
                        modelType = request.modelType,
                        thinkingStartTime = request.thinkingStartTime,
                        thinkingEndTime = request.thinkingEndTime,
                        thinkingDuration = request.thinkingDuration,
                        thinkingRaw = request.thinkingRaw,
                        content = request.content,
                        messageState = request.messageState,
                        pipelineStep = request.pipelineStep,
                        webSearchSources = request.webSearchSources,
                        artifacts = request.artifacts,
                        generatedMediaUris = request.generatedMediaUris,
                        generatedMediaAssetIds = request.generatedMediaAssetIds,
                        generatedMediaTypes = request.generatedMediaTypes,
                        generatedMediaPrompts = request.generatedMediaPrompts,
                        transcriptSegments = request.transcriptSegments,
                        telemetry = request.telemetry,
                    )
                },
            )
        }

        override suspend fun updateArtifactExportPreference(
            artifactId: String,
            format: MimeType,
        ) {
            documentDao.updateTargetFormat(artifactId = artifactId, targetFormat = format)
            triggerSync()
        }

        /**
         * Returns messages that have incomplete state for COUNCIL pipeline resume.
         * Filters for PROCESSING, THINKING, or GENERATING state messages.
         */
        override suspend fun getIncompleteCouncilMessages(chatId: ChatId): List<Message> = readDelegate.getIncompleteCouncilMessages(chatId)

        override suspend fun deleteChat(chatId: ChatId) {
            transactionProvider.runInTransaction {
                messageDao.softDeleteAllActiveByChatId(chatId)
                messageFileDao.softDeleteByChatId(chatId)
                val rowsAffected = chatDao.softDeleteById(chatId)
                require(rowsAffected > 0) { "Chat not found with id: $chatId" }
                // Soft-delete related generated documents so sync doesn't resurrect them later.
                documentDao.softDeleteByChatId(chatId)
            }
            triggerSync()
        }

        override suspend fun deleteAllChats() {
            // Deletion scope is frozen at confirmation time (ENC-632): cloud
            // purge may only remove records at or before this instant.
            val purgeCutoffMillis = System.currentTimeMillis()
            transactionProvider.runInTransaction {
                cleanupDao.deleteChats()
                cleanupDao.deleteMessages()
                cleanupDao.deleteMessageTranscriptSegments()
                cleanupDao.deleteChatSummaries()
                cleanupDao.deleteMessageFiles()
                cleanupDao.deleteDocuments()
                cleanupDao.deleteVisionAnalysis()
                cleanupDao.deleteWebSearchSources()
                cleanupDao.deleteEmbeddings()
            }
            syncTrigger.triggerCloudChatsPurge(purgeCutoffMillis)
        }

        override suspend fun renameChat(
            chatId: ChatId,
            newName: String,
        ) {
            val encryptedName =
                healer.requireEncrypted(
                    SensitiveFieldRef("ChatEntity", "name", PersistenceBoundary.ROOM),
                    chatId.value,
                    newName,
                ) ?: newName
            val rowsAffected = chatDao.updateName(chatId, encryptedName)
            require(rowsAffected > 0) { "Chat not found with id: $chatId" }
            triggerSync()
        }

        override fun searchChats(
            query: String,
            messageIds: List<MessageId>,
        ): Flow<List<Chat>> =
            chatDao.searchChats(query, messageIds).mapLatest { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs).toDomain() }
                readRepairApplier.apply(repairs)
                out
            }

        override suspend fun getChatsByIds(ids: List<ChatId>): Map<ChatId, Chat> {
            if (ids.isEmpty()) return emptyMap()
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out =
                chatDao.getChatsByIds(ids).associate {
                    it.id to SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs).toDomain()
                }
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun markWebSearchSourceExtracted(url: String) {
            webSearchSourceDao.markExtracted(url)
            triggerSync()
        }

        override suspend fun markWebSearchSourcesExtracted(urls: List<String>) {
            urls.forEach { webSearchSourceDao.markExtracted(it) }
            triggerSync()
        }

        internal companion object {
            const val PRESERVED_BLANK_ARTIFACT_REINSERT_MAX_CHARS = 50
        }
    }
