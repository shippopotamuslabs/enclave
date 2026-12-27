package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentDao
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageWithFiles
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.chat.toDomain
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toDomain
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.logging.NoOpLoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.chat.isLive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private const val TAG = "ChatRepositoryImplReadDelegate"

// ENC-1195 (LongParameterList, 8 params): Cohesive read-delegate inputs; grouping rejected: the delegate is constructed once by ChatRepositoryImpl with named ports.
@Suppress("LongParameterList")
internal class ChatRepositoryImplReadDelegate(
    private val messageDao: MessageDao,
    private val messageTranscriptSegmentDao: MessageTranscriptSegmentDao,
    private val webSearchSourceDao: WebSearchSourceDao,
    private val documentDao: DocumentDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val readRepairApplier: SensitiveRoomReadRepairApplier,
    private val activeChatTurnSnapshotPort: ActiveChatTurnSnapshotPort,
    private val loggingPort: LoggingPort = NoOpLoggingPort,
) {
    internal data class ChatStreamFrame(
        val messages: List<MessageWithFiles>,
        val webSearchSources: List<WebSearchSourceEntity>,
        val documents: List<DocumentEntity>,
        val segmentRows: List<MessageTranscriptSegmentEntity>,
    )

    private fun decryptSegments(
        rows: List<MessageTranscriptSegmentEntity>,
        repairs: MutableList<SensitiveRoomReadRepair>,
    ): List<MessageTranscriptSegment> =
        rows.sortedBy { it.ordinal }.mapNotNull { seg ->
            val decrypted = SensitiveEntityFieldEncryptors.decrypt(seg, healer, repairs)
            val domain = decrypted.toDomain()
            if (domain != null) {
                domain
            } else {
                loggingPort.warning(
                    TAG,
                    "Skipping transcript segment kind=${decrypted.kind} id=${decrypted.id} ordinal=${decrypted.ordinal}",
                )
                null
            }
        }

    private data class PreparedRoomMessage(
        val messageWithFiles: MessageWithFiles,
        val webSearchSources: List<WebSearchSourceEntity>,
        val documents: List<DocumentEntity>,
        val displayUpdatedAt: Long,
    )

    // Stored RUNNING surfaces as INTERRUPTED only when no live snapshot backs the message; unknown liveness (null) keeps RUNNING and the stored row is never rewritten.
    private fun normalizeRunningToolCalls(
        segments: List<MessageTranscriptSegment>,
        isLive: Boolean?,
    ): List<MessageTranscriptSegment> {
        if (isLive != false || !segments.hasRunningToolCall()) return segments
        return segments.map { segment ->
            if (segment is MessageTranscriptSegment.ToolCalls) {
                segment.copy(
                    calls =
                        segment.calls.map { call ->
                            if (call.status == ToolCallStatus.RUNNING) {
                                call.copy(status = ToolCallStatus.INTERRUPTED)
                            } else {
                                call
                            }
                        },
                )
            } else {
                segment
            }
        }
    }

    private fun List<MessageTranscriptSegment>.hasRunningToolCall(): Boolean =
        any { segment ->
            segment is MessageTranscriptSegment.ToolCalls &&
                segment.calls.any { it.status == ToolCallStatus.RUNNING }
        }

    // Null means liveness is unknown (lookup failed); normalization keeps RUNNING in that case.
    private fun liveSnapshotFlow(
        chatId: ChatId,
        messageId: MessageId,
    ): Flow<Boolean?> {
        val liveStates: Flow<Boolean?> =
            activeChatTurnSnapshotPort.observeForMessage(chatId, messageId)
                .map { snapshot -> snapshot?.messages?.get(messageId)?.isLive ?: false }
        return liveStates
            .catch { error ->
                if (error is CancellationException) throw error
                loggingPort.warning(TAG, "Live snapshot observation failed for message $messageId", error)
                emit(null)
            }.distinctUntilChanged()
    }

    private fun assembleMessages(
        prepared: List<PreparedRoomMessage>,
        segmentsByMessageId: Map<MessageId, List<MessageTranscriptSegment>>,
    ): List<Message> =
        prepared.map { roomMessage ->
            roomMessage.messageWithFiles.toDomain(
                webSearchSources = roomMessage.webSearchSources,
                documents = roomMessage.documents,
                transcriptSegments = segmentsByMessageId[roomMessage.messageWithFiles.message.id] ?: emptyList(),
                displayUpdatedAt = roomMessage.displayUpdatedAt,
            )
        }

    private data class PreparedFrame(
        val messages: List<PreparedRoomMessage>,
        val rawSegmentsByMessageId: Map<MessageId, List<MessageTranscriptSegment>>,
    )

    private suspend fun prepareFrame(frame: ChatStreamFrame): PreparedFrame {
        val repairs = mutableListOf<SensitiveRoomReadRepair>()
        val sourcesByMessageId = frame.webSearchSources.groupBy { it.messageId }
        val documentsByMessageId = frame.documents.groupBy { it.messageId }
        val segmentRowsByMessageId = frame.segmentRows.groupBy { it.messageId }
        val rawSegmentsByMessageId =
            segmentRowsByMessageId.mapValues { entry ->
                decryptSegments(entry.value, repairs)
            }
        val prepared =
            frame.messages.map { msgWithFiles ->
                val decryptedMsg = SensitiveEntityFieldEncryptors.decrypt(msgWithFiles.message, healer, repairs)
                val decryptedFiles =
                    msgWithFiles.files.map { SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs) }
                val decryptedSources =
                    sourcesByMessageId[msgWithFiles.message.id]
                        ?.map { source -> SensitiveEntityFieldEncryptors.decrypt(source, healer, repairs) }
                        ?: emptyList()
                val decryptedDocuments =
                    documentsByMessageId[msgWithFiles.message.id]
                        ?.map { document -> SensitiveEntityFieldEncryptors.decrypt(document, healer, repairs) }
                        ?: emptyList()
                PreparedRoomMessage(
                    messageWithFiles = msgWithFiles.copy(message = decryptedMsg, files = decryptedFiles),
                    webSearchSources = decryptedSources,
                    documents = decryptedDocuments,
                    displayUpdatedAt =
                        maxOf(
                            decryptedMsg.updatedAt,
                            decryptedFiles.maxOfOrNull { file -> file.updatedAt } ?: decryptedMsg.updatedAt,
                            sourcesByMessageId[msgWithFiles.message.id]
                                ?.maxOfOrNull { source -> source.updatedAt } ?: decryptedMsg.updatedAt,
                            documentsByMessageId[msgWithFiles.message.id]
                                ?.maxOfOrNull { document -> document.updatedAt } ?: decryptedMsg.updatedAt,
                            segmentRowsByMessageId[msgWithFiles.message.id]
                                ?.maxOfOrNull { segment -> segment.updatedAt } ?: decryptedMsg.updatedAt,
                        ),
                )
            }
        readRepairApplier.apply(repairs)
        return PreparedFrame(messages = prepared, rawSegmentsByMessageId = rawSegmentsByMessageId)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getMessagesForChat(chatId: ChatId): Flow<List<Message>> {
        // Combine the message table Flow with a web_search_source table Flow.
        // Without this, markExtracted on web_search_source would not cause the
        // Flow to emit, and the UI wouldn't know when a source was extracted.
        return combine(
            messageDao.getMessagesByChatIdFlow(chatId),
            webSearchSourceDao.getByChatIdFlow(chatId),
            documentDao.getDocumentsByChatIdFlow(chatId),
            messageTranscriptSegmentDao.observeSegmentsForChat(chatId),
        ) { messages, webSearchSources, documents, segmentRows ->
            ChatStreamFrame(messages, webSearchSources, documents, segmentRows)
        }.flatMapLatest { frame ->
            val preparedFrame = prepareFrame(frame)
            val prepared = preparedFrame.messages
            val rawSegmentsByMessageId = preparedFrame.rawSegmentsByMessageId
            val runningMessageIds =
                rawSegmentsByMessageId.entries
                    .filter { (_, segments) -> segments.hasRunningToolCall() }
                    .map { (messageId, _) -> messageId }
            if (runningMessageIds.isEmpty()) {
                flowOf(assembleMessages(prepared, rawSegmentsByMessageId))
            } else {
                combine(runningMessageIds.map { messageId -> liveSnapshotFlow(chatId, messageId) }) { liveStates ->
                    val liveByMessageId = runningMessageIds.zip(liveStates.asList()).toMap()
                    val normalizedByMessageId =
                        rawSegmentsByMessageId.mapValues { (messageId, segments) ->
                            normalizeRunningToolCalls(segments, liveByMessageId[messageId])
                        }
                    assembleMessages(prepared, normalizedByMessageId)
                }
            }
        }
    }

    /**
     * Returns messages that have incomplete state for COUNCIL pipeline resume.
     * Filters for PROCESSING, THINKING, or GENERATING state messages.
     */
    suspend fun getIncompleteCouncilMessages(chatId: ChatId): List<Message> {
        val incompleteStates =
            listOf(
                MessageState.PROCESSING,
                MessageState.THINKING,
                MessageState.GENERATING,
            )
        val entities = messageDao.getMessagesByStates(chatId, incompleteStates)
        val repairs = mutableListOf<SensitiveRoomReadRepair>()
        val out =
            entities.map { msgWithFiles ->
                val decryptedMsg = SensitiveEntityFieldEncryptors.decrypt(msgWithFiles.message, healer, repairs)
                val decryptedFiles =
                    msgWithFiles.files.map { SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs) }
                msgWithFiles.copy(message = decryptedMsg, files = decryptedFiles).toDomain()
            }
        readRepairApplier.apply(repairs)
        return out
    }
}
