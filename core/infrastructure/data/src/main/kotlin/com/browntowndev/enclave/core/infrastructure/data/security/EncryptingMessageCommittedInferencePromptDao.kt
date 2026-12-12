package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptEntity
import com.browntowndev.enclave.domain.model.chat.MessageId

/**
 * Encrypts committed inference prompt text in the existing string column.
 * The store keeps a plaintext cache and does not own ciphertext or read-repair writes.
 */
class EncryptingMessageCommittedInferencePromptDao(
    private val delegate: MessageCommittedInferencePromptDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val readRepairApplier: SensitiveRoomRepairSink,
) : MessageCommittedInferencePromptDao {
    override suspend fun insertOrUpdate(entity: MessageCommittedInferencePromptEntity) {
        delegate.insertOrUpdate(SensitiveEntityFieldEncryptors.encrypt(entity, healer))
    }

    override suspend fun getByMessageId(messageId: MessageId): MessageCommittedInferencePromptEntity? {
        val raw = delegate.getByMessageId(messageId) ?: return null
        val repairs = mutableListOf<SensitiveRoomReadRepair>()
        val decrypted = SensitiveEntityFieldEncryptors.decrypt(raw, healer, repairs)
        readRepairApplier.apply(repairs)
        return decrypted
    }

    override suspend fun getByMessageIds(messageIds: List<MessageId>): List<MessageCommittedInferencePromptEntity> {
        val repairs = mutableListOf<SensitiveRoomReadRepair>()
        val decrypted = delegate.getByMessageIds(messageIds).map { SensitiveEntityFieldEncryptors.decrypt(it, healer, repairs) }
        readRepairApplier.apply(repairs)
        return decrypted
    }

    override suspend fun deleteByMessageId(messageId: MessageId) {
        delegate.deleteByMessageId(messageId)
    }
}
