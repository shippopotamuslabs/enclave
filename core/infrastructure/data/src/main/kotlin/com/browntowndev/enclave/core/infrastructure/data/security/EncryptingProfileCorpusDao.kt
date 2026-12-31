package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusConversationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusMessageEntity

/**
 * Encrypts imported corpus title, seed text, and message content in the existing string columns.
 * Search cannot use SQL LIKE once those columns are ciphertext, so it filters after a single
 * batch decrypt and keeps the selected-conversation ordering.
 */
// ENC-1433: implements ProfileCorpusDao in full and adds decrypt-on-read over the delegate; the count mirrors that DAO surface.
@Suppress("TooManyFunctions")
class EncryptingProfileCorpusDao(
    private val delegate: ProfileCorpusDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val readRepairApplier: SensitiveRoomRepairSink,
) : ProfileCorpusDao {
    override suspend fun insertConversation(entity: ProfileCorpusConversationEntity) {
        delegate.insertConversation(SensitiveEntityFieldEncryptors.encrypt(entity, healer))
    }

    override suspend fun insertConversations(entities: List<ProfileCorpusConversationEntity>) {
        delegate.insertConversations(entities.map { SensitiveEntityFieldEncryptors.encrypt(it, healer) })
    }

    override suspend fun insertMessages(entities: List<ProfileCorpusMessageEntity>) {
        delegate.insertMessages(entities.map { SensitiveEntityFieldEncryptors.encrypt(it, healer) })
    }

    override suspend fun getConversationById(id: String): ProfileCorpusConversationEntity? =
        delegate.getConversationById(id)?.let { decryptConversation(it) }

    override suspend fun getMessageById(id: String): ProfileCorpusMessageEntity? = delegate.getMessageById(id)?.let { decryptMessage(it) }

    override suspend fun getConversationsForRun(runId: String): List<ProfileCorpusConversationEntity> =
        delegate.getConversationsForRun(runId).map { decryptConversation(it) }

    override suspend fun getSelectedConversations(runId: String): List<ProfileCorpusConversationEntity> =
        delegate.getSelectedConversations(runId).map { decryptConversation(it) }

    override suspend fun getMessagesForConversation(conversationId: String): List<ProfileCorpusMessageEntity> =
        delegate.getMessagesForConversation(conversationId).map { decryptMessage(it) }

    override suspend fun getUserMessagesForRun(runId: String): List<ProfileCorpusMessageEntity> =
        delegate.getUserMessagesForRun(runId).map { decryptMessage(it) }

    override suspend fun getConversationCount(runId: String): Int = delegate.getConversationCount(runId)

    override suspend fun getTotalSelectedUserTokens(runId: String): Int? = delegate.getTotalSelectedUserTokens(runId)

    override suspend fun updateConversation(entity: ProfileCorpusConversationEntity) {
        delegate.updateConversation(SensitiveEntityFieldEncryptors.encrypt(entity, healer))
    }

    override suspend fun updateSignalScore(
        id: String,
        score: Float,
    ) {
        delegate.updateSignalScore(id, score)
    }

    override suspend fun updateClusterId(
        id: String,
        clusterId: Int,
    ) {
        delegate.updateClusterId(id, clusterId)
    }

    override suspend fun updateSelected(
        id: String,
        selected: Boolean,
    ) {
        delegate.updateSelected(id, selected)
    }

    override suspend fun deleteConversationsForRun(runId: String) {
        delegate.deleteConversationsForRun(runId)
    }

    override suspend fun deleteMessagesForRun(runId: String) {
        delegate.deleteMessagesForRun(runId)
    }

    override suspend fun searchSelectedConversations(
        runId: String,
        query: String,
        limit: Int,
    ): List<ProfileCorpusConversationEntity> {
        val needle = query.removePrefix("%").removeSuffix("%")
        val selected =
            delegate
                .getSelectedConversations(runId)
                .map { decryptConversation(it, persistRepairs = false) }
                .sortedWith(selectedConversationOrder)
        if (needle.isEmpty()) return selected.take(limit)
        val userContentByConversation =
            delegate
                .getUserMessagesForRun(runId)
                .map { decryptMessage(it, persistRepairs = false) }
                .groupBy { it.conversationId }
        return selected
            .filter { conversation ->
                conversation.title.contains(needle, ignoreCase = true) ||
                    userContentByConversation[conversation.id].orEmpty().any { message ->
                        message.content.contains(needle, ignoreCase = true)
                    }
            }.take(limit)
    }

    override suspend fun getMessagesPage(
        conversationId: String,
        pageSize: Int,
        offset: Int,
    ): List<ProfileCorpusMessageEntity> = delegate.getMessagesPage(conversationId, pageSize, offset).map { decryptMessage(it) }

    private suspend fun decryptConversation(
        raw: ProfileCorpusConversationEntity,
        persistRepairs: Boolean = true,
    ): ProfileCorpusConversationEntity {
        val repairs = mutableListOf<SensitiveRoomReadRepair>()
        val decrypted = SensitiveEntityFieldEncryptors.decrypt(raw, healer, repairs)
        if (persistRepairs) readRepairApplier.apply(repairs)
        return decrypted
    }

    private suspend fun decryptMessage(
        raw: ProfileCorpusMessageEntity,
        persistRepairs: Boolean = true,
    ): ProfileCorpusMessageEntity {
        val repairs = mutableListOf<SensitiveRoomReadRepair>()
        val decrypted = SensitiveEntityFieldEncryptors.decrypt(raw, healer, repairs)
        if (persistRepairs) readRepairApplier.apply(repairs)
        return decrypted
    }

    private companion object {
        val selectedConversationOrder: Comparator<ProfileCorpusConversationEntity> =
            compareByDescending<ProfileCorpusConversationEntity> { conversation ->
                conversation.signalScore ?: Float.NEGATIVE_INFINITY
            }.thenByDescending { conversation -> conversation.createdAtMs ?: Long.MIN_VALUE }
    }
}
