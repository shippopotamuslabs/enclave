package com.browntowndev.enclave.core.infrastructure.data.repository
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
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.MessageState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest

private const val TAG = "ChatRepositoryImplReadDelegate"

// ENC-1195 (LongParameterList, 7 params): Cohesive read-delegate inputs; grouping rejected: the delegate is constructed once by ChatRepositoryImpl with named ports.
@Suppress("LongParameterList")
internal class ChatRepositoryImplReadDelegate(
    private val messageDao: MessageDao,
    private val messageTranscriptSegmentDao: MessageTranscriptSegmentDao,
    private val webSearchSourceDao: WebSearchSourceDao,
    private val documentDao: DocumentDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val readRepairApplier: SensitiveRoomReadRepairApplier,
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
        }.mapLatest { frame ->
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val sourcesByMessageId = frame.webSearchSources.groupBy { it.messageId }
            val documentsByMessageId = frame.documents.groupBy { it.messageId }
            val segmentRowsByMessageId = frame.segmentRows.groupBy { it.messageId }
            val segmentsByMessageId =
                segmentRowsByMessageId.mapValues { entry -> decryptSegments(entry.value, repairs) }
            val out =
                frame.messages.map { msgWithFiles ->
                    val decryptedMsg = SensitiveEntityFieldEncryptors.decrypt(msgWithFiles.message, healer, repairs)
                    val decryptedFiles =
                        msgWithFiles.files.map { SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs) }
                    msgWithFiles.copy(message = decryptedMsg, files = decryptedFiles).toDomain(
                        webSearchSources =
                            sourcesByMessageId[msgWithFiles.message.id]
                                ?.map { source ->
                                    SensitiveEntityFieldEncryptors.decrypt(source, healer, repairs)
                                }
                                ?: emptyList(),
                        documents =
                            documentsByMessageId[msgWithFiles.message.id]
                                ?.map { document -> SensitiveEntityFieldEncryptors.decrypt(document, healer, repairs) }
                                ?: emptyList(),
                        transcriptSegments = segmentsByMessageId[msgWithFiles.message.id] ?: emptyList(),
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
            out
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
