package com.browntowndev.enclave.core.infrastructure.data.repository.message

import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toDomain
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatSummary
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.ResolvedImageTarget
import com.browntowndev.enclave.domain.model.chat.selectLatestImageBearingUserMessage
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MessageReadCoordinator
    @Inject
    constructor(
        private val messageDao: MessageDao,
        private val chatSummaryDao: ChatSummaryDao,
        private val encryption: MessageEncryptionCoordinator,
        private val persistence: MessagePersistenceCoordinator,
        private val healer: SensitivePersistenceSelfHealer,
        private val readRepairApplier: SensitiveRoomReadRepairApplier,
    ) {
        suspend fun getMessageById(id: MessageId): Message? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = messageDao.getMessageById(id)?.let { encryption.decryptMessageWithFiles(it, repairs) }?.toDomain()
            readRepairApplier.apply(repairs)
            return out
        }

        suspend fun getMessagesForChat(chatId: ChatId): List<Message> {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = messageDao.getMessagesByChatId(chatId).map { encryption.decryptMessageWithFiles(it, repairs).toDomain() }
            readRepairApplier.apply(repairs)
            return out
        }

        suspend fun resolveLatestImageBearingUserMessage(
            chatId: ChatId,
            currentUserMessageId: MessageId,
        ): ResolvedImageTarget? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val currentUserMessage =
                messageDao
                    .getMessageById(currentUserMessageId)
                    ?.let { encryption.decryptMessageWithFiles(it, repairs) }
                    ?.toDomain()
            // Lazy: a current message bearing images resolves here
            // without loading the full chat history.
            selectLatestImageBearingUserMessage(
                currentUserMessage = currentUserMessage,
                history = null,
                currentUserMessageId = currentUserMessageId,
            )?.let { resolved ->
                readRepairApplier.apply(repairs)
                return resolved
            }
            val messages = messageDao.getMessagesByChatId(chatId).map { encryption.decryptMessageWithFiles(it, repairs).toDomain() }
            readRepairApplier.apply(repairs)
            return selectLatestImageBearingUserMessage(
                currentUserMessage = currentUserMessage,
                history = messages,
                currentUserMessageId = currentUserMessageId,
            )
        }

        suspend fun searchMessagesInChat(
            chatId: ChatId,
            queryVector: FloatArray,
            limit: Int,
        ): List<Message> {
            val messageIds = persistence.searchSimilarMessages(queryVector, limit)
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = messageDao.getMessagesForChat(chatId, messageIds).map { encryption.decryptMessageWithFiles(it, repairs).toDomain() }
            readRepairApplier.apply(repairs)
            return out
        }

        suspend fun searchMessagesAcrossChats(
            queryVector: FloatArray,
            limit: Int,
        ): List<Message> {
            val messageIds = persistence.searchSimilarMessages(queryVector, limit)
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = messageDao.getMessages(messageIds).first().map { encryption.decryptMessageWithFiles(it, repairs).toDomain() }
            readRepairApplier.apply(repairs)
            return out
        }

        suspend fun getMessagesAround(
            chatId: ChatId,
            timestamp: Long,
            before: Int,
            after: Int,
        ): List<Message> {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val beforeMessages =
                messageDao.getMessagesBefore(chatId, timestamp, before).reversed().map {
                    encryption.decryptMessageWithFiles(it, repairs).toDomain()
                }
            val afterMessages =
                messageDao.getMessagesAfter(chatId, timestamp, after).map {
                    encryption.decryptMessageWithFiles(it, repairs).toDomain()
                }
            readRepairApplier.apply(repairs)
            return beforeMessages + afterMessages
        }

        suspend fun getChatSummary(chatId: ChatId): ChatSummary? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out =
                chatSummaryDao.getSummaryForChatSync(chatId)?.let {
                    SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs).toDomain()
                }
            readRepairApplier.apply(repairs)
            return out
        }
    }

private fun com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryEntity.toDomain(): ChatSummary =
    ChatSummary(
        chatId = this.chatId,
        content = this.content,
        lastSummarizedMessageId = this.lastSummarizedMessageId,
    )
