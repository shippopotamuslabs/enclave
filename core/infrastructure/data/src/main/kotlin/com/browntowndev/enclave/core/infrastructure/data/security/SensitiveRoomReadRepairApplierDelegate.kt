package com.browntowndev.enclave.core.infrastructure.data.security
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId

// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class SensitiveRoomReadRepairApplierDelegate(
    private val chatDao: ChatDao,
    private val messageDao: MessageDao,
    private val messageFileDao: MessageFileDao,
    private val chatSummaryDao: ChatSummaryDao,
    private val memoriesDao: MemoriesDao,
    private val messageVisionAnalysisDao: MessageVisionAnalysisDao,
    private val webSearchSourceDao: WebSearchSourceDao,
    private val messageTranscriptSegmentDao: MessageTranscriptSegmentDao,
    private val documentDao: DocumentDao,
    private val apiCredentialsDao: ApiCredentialsDao,
) {
    suspend fun applyChat(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val chat = chatDao.getChatById(ChatId(entityId)) ?: return
        val name = fields["name"] ?: return
        val ts = System.currentTimeMillis()
        chatDao.update(chat.copy(name = name, pendingSync = 1, updatedAt = ts))
    }

    suspend fun applyMessage(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val row = messageDao.getMessageById(MessageId(entityId)) ?: return
        val ts = System.currentTimeMillis()
        var m = row.message
        for ((field, enc) in fields) {
            m =
                when (field) {
                    "content" -> m.copy(content = enc, pendingSync = 1, updatedAt = ts)
                    "imageUrisJson" -> m.copy(imageUrisJson = enc, pendingSync = 1, updatedAt = ts)
                    "thinkingRaw" -> m.copy(thinkingRaw = enc, pendingSync = 1, updatedAt = ts)
                    "artifactsJson" -> m.copy(artifactsJson = enc, pendingSync = 1, updatedAt = ts)
                    "generatedMediaUrisJson" -> m.copy(generatedMediaUrisJson = enc, pendingSync = 1, updatedAt = ts)
                    "generatedMediaAssetIdsJson" -> m.copy(generatedMediaAssetIdsJson = enc, pendingSync = 1, updatedAt = ts)
                    "generatedMediaPromptsJson" -> m.copy(generatedMediaPromptsJson = enc, pendingSync = 1, updatedAt = ts)
                    else -> m
                }
        }
        messageDao.update(m)
    }

    suspend fun applyMessageFile(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val file = messageFileDao.getById(entityId) ?: return
        val ts = System.currentTimeMillis()
        var f = file
        for ((field, enc) in fields) {
            f =
                when (field) {
                    "name" -> f.copy(name = enc, pendingSync = 1, updatedAt = ts)
                    "content" -> f.copy(content = enc, pendingSync = 1, updatedAt = ts)
                    "remoteUrl" -> f.copy(remoteUrl = enc, pendingSync = 1, updatedAt = ts)
                    "stagingRemoteUrl" -> f.copy(stagingRemoteUrl = enc, pendingSync = 1, updatedAt = ts)
                    else -> f
                }
        }
        messageFileDao.insert(f)
    }

    suspend fun applyChatSummary(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val summary = chatSummaryDao.getSummaryForChatSync(ChatId(entityId)) ?: return
        val content = fields["content"] ?: return
        val ts = System.currentTimeMillis()
        chatSummaryDao.insertOrUpdateSummary(summary.copy(content = content, pendingSync = 1, updatedAt = ts))
    }

    suspend fun applyMemory(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val memory = memoriesDao.getMemoryById(entityId) ?: return
        val content = fields["content"] ?: return
        val ts = System.currentTimeMillis()
        memoriesDao.updateMemory(memory.copy(content = content, pendingSync = 1, updatedAt = ts))
    }

    suspend fun applyVisionAnalysis(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val row = messageVisionAnalysisDao.getById(entityId) ?: return
        val ts = System.currentTimeMillis()
        var v = row
        for ((field, enc) in fields) {
            v =
                when (field) {
                    "imageUri" -> v.copy(imageUri = enc, pendingSync = 1, updatedAt = ts)
                    "promptText" -> v.copy(promptText = enc, pendingSync = 1, updatedAt = ts)
                    "analysisText" -> v.copy(analysisText = enc, pendingSync = 1, updatedAt = ts)
                    else -> v
                }
        }
        messageVisionAnalysisDao.upsert(v)
    }

    suspend fun applyWebSearchSource(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val source = webSearchSourceDao.getById(entityId) ?: return
        val ts = System.currentTimeMillis()
        var s = source
        for ((field, enc) in fields) {
            s =
                when (field) {
                    "title" -> s.copy(title = enc, pendingSync = 1, updatedAt = ts)
                    "url" -> s.copy(url = enc, pendingSync = 1, updatedAt = ts)
                    "content" -> s.copy(content = enc, pendingSync = 1, updatedAt = ts)
                    else -> s
                }
        }
        webSearchSourceDao.upsert(s)
    }

    suspend fun applyTranscriptSegment(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val seg = messageTranscriptSegmentDao.getById(entityId) ?: return
        val text = fields["text"] ?: return
        val ts = System.currentTimeMillis()
        messageTranscriptSegmentDao.upsert(seg.copy(text = text, pendingSync = 1, updatedAt = ts))
    }

    suspend fun applyDocument(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val doc = documentDao.getDocumentById(entityId) ?: return
        val ts = System.currentTimeMillis()
        var d = doc
        for ((field, enc) in fields) {
            d =
                when (field) {
                    "json" -> d.copy(json = enc, pendingSync = 1, updatedAt = ts)
                    "title" -> d.copy(title = enc, pendingSync = 1, updatedAt = ts)
                    "author" -> d.copy(author = enc, pendingSync = 1, updatedAt = ts)
                    else -> d
                }
        }
        documentDao.updateDocument(d)
    }

    suspend fun applyApiCredentials(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val row = apiCredentialsDao.getById(ApiCredentialsId(entityId)) ?: return
        val ts = System.currentTimeMillis()
        var e = row
        for ((field, enc) in fields) {
            e =
                when (field) {
                    "displayName" -> e.copy(displayName = enc, pendingSync = 1, updatedAt = ts)
                    "baseUrl" -> e.copy(baseUrl = enc, pendingSync = 1, updatedAt = ts)
                    else -> e
                }
        }
        apiCredentialsDao.update(e)
    }
}
