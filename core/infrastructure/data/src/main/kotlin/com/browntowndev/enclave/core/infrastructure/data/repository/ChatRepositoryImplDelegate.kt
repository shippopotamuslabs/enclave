package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.security.PersistenceBoundary
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldRef
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import kotlinx.serialization.json.Json
import java.util.UUID

internal fun encodeMediaListJson(values: List<String>): String? =
    if (values.isNotEmpty()) {
        Json.encodeToString(values)
    } else {
        null
    }

internal class ChatRepositoryImplDelegate(
    private val messageDao: MessageDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val triggerSync: () -> Unit,
) {
    suspend fun updateMessageState(
        messageId: MessageId,
        messageState: MessageState,
        failureKind: String?,
        failureCorrelationId: String?,
    ) {
        // Single UPDATE: state and kind land together (slice G chomp).
        // Callers pass failureKind explicitly (null clears) — no default
        // so an omitted kind cannot silently clear a stored FAILED kind.
        // The correlation id follows the same explicit-pass rule (ENC-1474).
        messageDao.updateMessageStateAndFailureKind(messageId, messageState, failureKind, failureCorrelationId)
        if (messageState.isTerminal) {
            messageDao.updateMessageCreatedAt(messageId, System.currentTimeMillis())
        }
        triggerSync()
    }

    suspend fun updateMessageContent(
        messageId: MessageId,
        content: String,
    ) {
        val encrypted =
            healer.requireEncrypted(
                SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM),
                messageId.value,
                content,
            ) ?: content
        messageDao.updateMessageContentText(messageId, encrypted)
        triggerSync()
    }

    suspend fun appendMessageContent(
        messageId: MessageId,
        content: String,
    ) {
        val existing =
            messageDao.getMessageById(messageId)?.message
                ?: throw IllegalArgumentException("Message not found with id: $messageId")
        val decryptedExisting =
            healer.decryptForRead(
                SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM),
                messageId.value,
                existing.content,
            ) ?: ""
        val merged = decryptedExisting + content
        val encrypted =
            healer.requireEncrypted(
                SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM),
                messageId.value,
                merged,
            ) ?: merged
        messageDao.updateMessageContentText(messageId, encrypted)
        triggerSync()
    }

    suspend fun setThinkingStartTime(messageId: MessageId) {
        messageDao.updateThinkingStartTime(messageId, System.currentTimeMillis())
        messageDao.updateMessageState(messageId, MessageState.THINKING)
        triggerSync()
    }

    suspend fun setThinkingEndTime(messageId: MessageId) {
        messageDao.updateThinkingEndTime(messageId, System.currentTimeMillis())
        triggerSync()
    }

    suspend fun appendThinkingRaw(
        messageId: MessageId,
        thinkingText: String,
    ) {
        val existing =
            messageDao.getMessageById(messageId)?.message
                ?: throw IllegalArgumentException("Message not found with id: $messageId")
        val decryptedExisting =
            healer
                .decryptForRead(
                    SensitiveFieldRef("MessageEntity", "thinkingRaw", PersistenceBoundary.ROOM),
                    messageId.value,
                    existing.thinkingRaw,
                ).orEmpty()
        val merged = decryptedExisting + thinkingText
        val encrypted =
            healer.requireEncrypted(
                SensitiveFieldRef("MessageEntity", "thinkingRaw", PersistenceBoundary.ROOM),
                messageId.value,
                merged,
            ) ?: merged
        messageDao.updateThinkingRaw(messageId, encrypted)
        triggerSync()
    }

    suspend fun clearThinking(messageId: MessageId) {
        messageDao.updateThinkingRaw(messageId, null)
        messageDao.updateThinkingStartTime(messageId, 0)
        messageDao.updateThinkingEndTime(messageId, 0)
        // Through updateMessageState (slice G chomp): clears any stale
        // failure_kind and stamps created_at with the terminal transition.
        updateMessageState(messageId, MessageState.COMPLETE, null, null)
    }

    suspend fun updateMessageModelType(
        messageId: MessageId,
        modelType: ModelType,
    ) {
        messageDao.updateMessageModelType(messageId, modelType)
        triggerSync()
    }

    suspend fun createAssistantMessage(
        chatId: ChatId,
        userMessageId: MessageId,
        modelType: ModelType,
        pipelineStep: PipelineStep?,
    ): MessageId {
        val entity =
            MessageEntity(
                id = MessageId(UUID.randomUUID().toString()),
                chatId = chatId,
                content = "",
                role = Role.ASSISTANT,
                userMessageId = userMessageId,
                messageState = MessageState.PROCESSING,
                modelType = modelType,
                pipelineStep = pipelineStep,
                pendingSync = 1,
            )
        messageDao.upsert(SensitiveEntityFieldEncryptors.encrypt(entity, healer))
        triggerSync()
        return entity.id
    }
}
