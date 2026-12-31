package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusConversationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusMessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsEntity

class FakeProfileCorpusDao : ProfileCorpusDao {
    var selectedConversationsResult: List<ProfileCorpusConversationEntity> = emptyList()
    val messagesForConversation = mutableMapOf<String, List<ProfileCorpusMessageEntity>>()
    val messagesPageResults = mutableMapOf<Triple<String, Int, Int>, List<ProfileCorpusMessageEntity>>()
    var searchSelectedResult: List<ProfileCorpusConversationEntity> = emptyList()
    val deleteMessagesForRunCalls = mutableListOf<String>()
    val deleteConversationsForRunCalls = mutableListOf<String>()

    val conversationsById = LinkedHashMap<String, ProfileCorpusConversationEntity>()
    val corpusMessagesById = LinkedHashMap<String, ProfileCorpusMessageEntity>()

    override suspend fun insertConversation(entity: ProfileCorpusConversationEntity) {
        conversationsById[entity.id] = entity
    }

    override suspend fun insertConversations(entities: List<ProfileCorpusConversationEntity>) {
        entities.forEach { conversationsById[it.id] = it }
    }

    override suspend fun insertMessages(entities: List<ProfileCorpusMessageEntity>) {
        entities.forEach { corpusMessagesById[it.id] = it }
    }

    override suspend fun getConversationsForRun(runId: String): List<ProfileCorpusConversationEntity> =
        conversationsById.values
            .filter { it.corpusRunId == runId }
            .sortedByDescending { it.createdAtMs }

    override suspend fun getSelectedConversations(runId: String): List<ProfileCorpusConversationEntity> =
        if (selectedConversationsResult.isNotEmpty()) {
            selectedConversationsResult
        } else {
            conversationsById.values
                .filter { it.corpusRunId == runId && it.selectedForAnalysis }
                .sortedWith(
                    compareByDescending<ProfileCorpusConversationEntity> { it.signalScore }
                        .thenByDescending { it.createdAtMs },
                )
        }

    override suspend fun getConversationById(id: String): ProfileCorpusConversationEntity? = conversationsById[id]

    override suspend fun getMessageById(id: String): ProfileCorpusMessageEntity? = corpusMessagesById[id]

    override suspend fun getMessagesForConversation(conversationId: String): List<ProfileCorpusMessageEntity> =
        if (messagesForConversation.containsKey(conversationId)) {
            messagesForConversation[conversationId] ?: emptyList()
        } else {
            corpusMessagesById.values
                .filter { it.conversationId == conversationId }
                .sortedBy { it.orderIndex }
        }

    override suspend fun getUserMessagesForRun(runId: String): List<ProfileCorpusMessageEntity> =
        corpusMessagesById.values
            .filter { it.corpusRunId == runId && it.role == "USER" }
            .sortedBy { it.orderIndex }

    override suspend fun getConversationCount(runId: String): Int = conversationsById.values.count { it.corpusRunId == runId }

    override suspend fun getTotalSelectedUserTokens(runId: String): Int? {
        val selected =
            conversationsById.values.filter { it.corpusRunId == runId && it.selectedForAnalysis }
        return if (selected.isEmpty()) null else selected.sumOf { it.userTokenCount }
    }

    override suspend fun updateConversation(entity: ProfileCorpusConversationEntity) {
        if (conversationsById.containsKey(entity.id)) {
            conversationsById[entity.id] = entity
        }
    }

    override suspend fun updateSignalScore(
        id: String,
        score: Float,
    ) {
        conversationsById[id]?.let { conversationsById[id] = it.copy(signalScore = score) }
    }

    override suspend fun updateClusterId(
        id: String,
        clusterId: Int,
    ) {
        conversationsById[id]?.let { conversationsById[id] = it.copy(clusterId = clusterId) }
    }

    override suspend fun updateSelected(
        id: String,
        selected: Boolean,
    ) {
        conversationsById[id]?.let { conversationsById[id] = it.copy(selectedForAnalysis = selected) }
    }

    override suspend fun deleteConversationsForRun(runId: String) {
        deleteConversationsForRunCalls += runId
        conversationsById.values
            .filter { it.corpusRunId == runId }
            .forEach { conversationsById.remove(it.id) }
    }

    override suspend fun deleteMessagesForRun(runId: String) {
        deleteMessagesForRunCalls += runId
        corpusMessagesById.values
            .filter { it.corpusRunId == runId }
            .forEach { corpusMessagesById.remove(it.id) }
    }

    override suspend fun searchSelectedConversations(
        runId: String,
        query: String,
        limit: Int,
    ): List<ProfileCorpusConversationEntity> {
        if (searchSelectedResult.isNotEmpty()) return searchSelectedResult
        val needle = query.trim('%')
        return conversationsById.values
            .filter { conversation ->
                conversation.corpusRunId == runId &&
                    conversation.selectedForAnalysis &&
                    (
                        conversation.title.contains(needle, ignoreCase = true) ||
                            corpusMessagesById.values.any { message ->
                                message.conversationId == conversation.id &&
                                    message.role == "USER" &&
                                    message.content.contains(needle, ignoreCase = true)
                            }
                    )
            }.sortedByDescending { it.signalScore }
            .take(limit)
    }

    override suspend fun getMessagesPage(
        conversationId: String,
        pageSize: Int,
        offset: Int,
    ): List<ProfileCorpusMessageEntity> =
        if (messagesPageResults.containsKey(Triple(conversationId, pageSize, offset))) {
            messagesPageResults[Triple(conversationId, pageSize, offset)] ?: emptyList()
        } else {
            corpusMessagesById.values
                .filter { it.conversationId == conversationId }
                .sortedBy { it.orderIndex }
                .drop(offset)
                .take(pageSize)
        }
}

class FakeProfileFindingsDao : ProfileFindingsDao {
    val insertCalls = mutableListOf<ProfileFindingsEntity>()
    var getAllResult: List<ProfileFindingsEntity> = emptyList()
    val getByCategoryResults = mutableMapOf<String, List<ProfileFindingsEntity>>()
    val getByCategoryCalls = mutableListOf<Pair<String, String>>()
    val deleteAllCalls = mutableListOf<String>()

    val findingsById = LinkedHashMap<String, ProfileFindingsEntity>()

    override suspend fun insert(entity: ProfileFindingsEntity): Long {
        insertCalls += entity
        findingsById[entity.id] = entity
        return 1L
    }

    override suspend fun getById(id: String): ProfileFindingsEntity? = findingsById[id]

    override suspend fun getAll(runId: String): List<ProfileFindingsEntity> =
        if (getAllResult.isNotEmpty()) {
            getAllResult
        } else {
            findingsById.values
                .filter { it.corpusRunId == runId }
                .sortedBy { it.createdAtMs }
        }

    override suspend fun getByCategory(
        runId: String,
        category: String,
    ): List<ProfileFindingsEntity> {
        getByCategoryCalls += runId to category
        // Programmed stub results win over stored rows (existing tests seed this way).
        getByCategoryResults[category]?.let { return it }
        return findingsById.values
            .filter { it.corpusRunId == runId && it.category == category }
            .sortedBy { it.createdAtMs }
    }

    override suspend fun deleteAll(runId: String) {
        deleteAllCalls += runId
        findingsById.values
            .filter { it.corpusRunId == runId }
            .forEach { findingsById.remove(it.id) }
    }
}

class FakeProfileAnalysisRunDao : ProfileAnalysisRunDao {
    var byRunIdResult: ProfileAnalysisRunEntity? = null
    val upsertCalls = mutableListOf<ProfileAnalysisRunEntity>()
    val deleteCalls = mutableListOf<String>()

    override suspend fun upsert(entity: ProfileAnalysisRunEntity) {
        upsertCalls += entity
    }

    override suspend fun getByRunId(runId: String): ProfileAnalysisRunEntity? = byRunIdResult

    override suspend fun delete(runId: String) {
        deleteCalls += runId
    }
}
