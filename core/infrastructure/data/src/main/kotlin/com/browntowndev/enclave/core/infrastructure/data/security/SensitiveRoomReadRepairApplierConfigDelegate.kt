package com.browntowndev.enclave.core.infrastructure.data.security
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioAlbumDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class SensitiveRoomReadRepairApplierConfigDelegate(
    private val apiModelConfigurationsDao: ApiModelConfigurationsDao,
    private val localModelConfigurationsDao: LocalModelConfigurationsDao,
    private val ttsProviderDao: TtsProviderDao,
    private val mediaProviderDao: MediaProviderDao,
    private val studioAlbumDao: StudioAlbumDao,
    private val studioMediaDao: StudioMediaDao,
    private val database: EnclaveDatabase,
) {
    suspend fun applyApiModelConfiguration(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val row = apiModelConfigurationsDao.getById(ApiModelConfigurationId(entityId)) ?: return
        val ts = System.currentTimeMillis()
        var e = row
        for ((field, enc) in fields) {
            e =
                when (field) {
                    "displayName" -> e.copy(displayName = enc, pendingSync = 1, updatedAt = ts)
                    "customHeaders" -> e.copy(customHeaders = enc, pendingSync = 1, updatedAt = ts)
                    "systemPrompt" -> e.copy(systemPrompt = enc, pendingSync = 1, updatedAt = ts)
                    else -> e
                }
        }
        apiModelConfigurationsDao.upsert(e)
    }

    suspend fun applyLocalModelConfiguration(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val row = localModelConfigurationsDao.getById(LocalModelConfigurationId(entityId)) ?: return
        val ts = System.currentTimeMillis()
        var e = row
        for ((field, enc) in fields) {
            e =
                when (field) {
                    "displayName" -> e.copy(displayName = enc, pendingSync = 1, updatedAt = ts)
                    "systemPrompt" -> e.copy(systemPrompt = enc, pendingSync = 1, updatedAt = ts)
                    else -> e
                }
        }
        localModelConfigurationsDao.upsert(e)
    }

    suspend fun applyTtsProvider(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val row = ttsProviderDao.getTtsProvider(entityId) ?: return
        val ts = System.currentTimeMillis()
        var e = row
        for ((field, enc) in fields) {
            e =
                when (field) {
                    "displayName" -> e.copy(displayName = enc, pendingSync = 1, updatedAt = ts)
                    "voiceName" -> e.copy(voiceName = enc, pendingSync = 1, updatedAt = ts)
                    "modelName" -> e.copy(modelName = enc, pendingSync = 1, updatedAt = ts)
                    "baseUrl" -> e.copy(baseUrl = enc, pendingSync = 1, updatedAt = ts)
                    else -> e
                }
        }
        ttsProviderDao.upsertTtsProvider(e)
    }

    suspend fun applyMediaProvider(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val row = mediaProviderDao.getMediaProvider(entityId) ?: return
        val ts = System.currentTimeMillis()
        var e = row
        for ((field, enc) in fields) {
            e =
                when (field) {
                    "displayName" -> e.copy(displayName = enc, pendingSync = 1, updatedAt = ts)
                    "modelName" -> e.copy(modelName = enc, pendingSync = 1, updatedAt = ts)
                    "baseUrl" -> e.copy(baseUrl = enc, pendingSync = 1, updatedAt = ts)
                    else -> e
                }
        }
        mediaProviderDao.upsert(e)
    }

    suspend fun applyStudioAlbum(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val name = fields["name"] ?: return
        studioAlbumDao.updateAlbumName(entityId, name)
    }

    suspend fun applyStudioMedia(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val row = studioMediaDao.getMediaById(entityId) ?: return
        val ts = System.currentTimeMillis()
        var e = row
        for ((field, enc) in fields) {
            e =
                when (field) {
                    "prompt" -> e.copy(prompt = enc, pendingSync = 1, updatedAt = ts)
                    "mediaUri" -> e.copy(mediaUri = enc, pendingSync = 1, updatedAt = ts)
                    "remoteUrl" -> e.copy(remoteUrl = enc, pendingSync = 1, updatedAt = ts)
                    "remoteThumbnailUrl" -> e.copy(remoteThumbnailUrl = enc, pendingSync = 1, updatedAt = ts)
                    "stagingRemoteUrl" -> e.copy(stagingRemoteUrl = enc, pendingSync = 1, updatedAt = ts)
                    else -> e
                }
        }
        studioMediaDao.insertMedia(e)
    }

    suspend fun applyProfileCorpusConversation(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val dao = database.profileCorpusDao()
        val row = dao.getConversationById(entityId) ?: return
        var updated = row
        for ((field, enc) in fields) {
            updated =
                when (field) {
                    "title" -> updated.copy(title = enc)
                    "embeddingSeedText" -> updated.copy(embeddingSeedText = enc)
                    else -> updated
                }
        }
        if (updated != row) dao.updateConversation(updated)
    }

    suspend fun applyProfileCorpusMessage(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val dao = database.profileCorpusDao()
        val row = dao.getMessageById(entityId) ?: return
        val content = fields["content"] ?: return
        if (content == row.content) return
        dao.insertMessages(listOf(row.copy(content = content)))
    }

    suspend fun applyProfileFindings(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val dao = database.profileFindingsDao()
        val row = dao.getById(entityId) ?: return
        val content = fields["content"] ?: return
        if (content == row.content) return
        dao.insert(row.copy(content = content))
    }

    suspend fun applyCommittedPrompt(
        entityId: String,
        fields: Map<String, String>,
    ) {
        val dao = database.messageCommittedInferencePromptDao()
        val row = dao.getByMessageId(MessageId(entityId)) ?: return
        val content = fields["inferenceContent"] ?: return
        if (content == row.inferenceContent) return
        dao.insertOrUpdate(row.copy(inferenceContent = content))
    }
}
