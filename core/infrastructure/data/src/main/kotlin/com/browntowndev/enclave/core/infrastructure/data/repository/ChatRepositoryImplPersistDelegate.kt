package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentDao
import com.browntowndev.enclave.core.infrastructure.data.local.DocumentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessagePersistPayload
import com.browntowndev.enclave.core.infrastructure.data.mapper.chat.toEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.infrastructure.data.security.PersistenceBoundary
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldRef
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.ThinkingData
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import java.util.UUID

internal data class PersistAllMessageDataParams(
    val messageId: MessageId,
    val modelType: ModelType,
    val thinkingStartTime: Long,
    val thinkingEndTime: Long,
    val thinkingDuration: Int?,
    val thinkingRaw: String?,
    val content: String,
    val messageState: MessageState,
    val pipelineStep: PipelineStep?,
    val webSearchSources: List<WebSearchSource>,
    val artifacts: List<com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest>,
    val generatedMediaUris: List<String>,
    val generatedMediaAssetIds: List<String>,
    val generatedMediaTypes: List<String>,
    val generatedMediaPrompts: List<String>,
    val transcriptSegments: List<MessageTranscriptSegment>,
    val telemetry: List<com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry>,
)

internal class ChatRepositoryImplPersistDelegate(
    private val messageDao: MessageDao,
    private val messageTranscriptSegmentDao: MessageTranscriptSegmentDao,
    private val webSearchSourceDao: WebSearchSourceDao,
    private val documentDao: DocumentDao,
    private val transactionProvider: com.browntowndev.enclave.application.port.repository.TransactionProviderPort,
    private val messageInferenceTelemetryDao: MessageInferenceTelemetryDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val triggerSync: () -> Unit,
) {
    fun buildMessagePersistPayload(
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
        mediaUrisJson: String?,
        mediaAssetIdsJson: String?,
        mediaTypesJson: String?,
        mediaPromptsJson: String?,
    ): MessagePersistPayload =
        MessagePersistPayload(
            messageId = messageId,
            modelType = modelType,
            thinkingStartTime = thinkingStartTime,
            thinkingEndTime = thinkingEndTime,
            thinkingDuration = thinkingDuration,
            thinkingRaw =
                thinkingRaw?.let { raw ->
                    healer.requireEncrypted(
                        SensitiveFieldRef("MessageEntity", "thinkingRaw", PersistenceBoundary.ROOM),
                        messageId.value,
                        raw,
                    )
                },
            content =
                healer.requireEncrypted(
                    SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM),
                    messageId.value,
                    content,
                ) ?: content,
            messageState = messageState,
            pipelineStep = pipelineStep,
            webSearchSources = webSearchSources.map { SensitiveEntityFieldEncryptors.encrypt(it.toEntity(), healer) },
            mediaUrisJson =
                mediaUrisJson?.let { json ->
                    healer.requireEncrypted(
                        SensitiveFieldRef("MessageEntity", "generatedMediaUrisJson", PersistenceBoundary.ROOM),
                        messageId.value,
                        json,
                    )
                },
            mediaAssetIdsJson =
                mediaAssetIdsJson?.let { json ->
                    healer.requireEncrypted(
                        SensitiveFieldRef("MessageEntity", "generatedMediaAssetIdsJson", PersistenceBoundary.ROOM),
                        messageId.value,
                        json,
                    )
                },
            mediaTypesJson = mediaTypesJson,
            mediaPromptsJson =
                mediaPromptsJson?.let { json ->
                    healer.requireEncrypted(
                        SensitiveFieldRef("MessageEntity", "generatedMediaPromptsJson", PersistenceBoundary.ROOM),
                        messageId.value,
                        json,
                    )
                },
        )

    suspend fun documentEntityForPersist(
        messageId: MessageId,
        artifact: com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest,
    ): DocumentEntity? {
        if (artifact.content.isBlank()) {
            val existing = documentDao.getDocumentById(artifact.artifactId) ?: return null
            return existing.takeIf { document ->
                document.json.length <= ChatRepositoryImpl.PRESERVED_BLANK_ARTIFACT_REINSERT_MAX_CHARS
            }
        }
        return SensitiveEntityFieldEncryptors.encrypt(
            DocumentEntity(
                id = artifact.artifactId,
                messageId = messageId,
                json = artifact.content,
                title = artifact.title,
                author = null,
                targetFormat = artifact.targetFormat,
                pendingSync = 1,
            ),
            healer,
        )
    }

    suspend fun saveAssistantMessage(
        messageId: MessageId,
        content: String,
        thinkingData: ThinkingData?,
    ) {
        val duration = thinkingData?.thinkingDurationSeconds

        messageDao.updateMessageContent(
            id = messageId,
            content =
                healer.requireEncrypted(
                    SensitiveFieldRef("MessageEntity", "content", PersistenceBoundary.ROOM),
                    messageId.value,
                    content,
                ) ?: content,
            thinkingDuration = duration,
            thinkingRaw =
                thinkingData?.rawFullThought?.let { raw ->
                    healer.requireEncrypted(
                        SensitiveFieldRef("MessageEntity", "thinkingRaw", PersistenceBoundary.ROOM),
                        messageId.value,
                        raw,
                    )
                },
        )
        triggerSync()
    }

    suspend fun persistWebSearchSources(
        messageId: MessageId,
        sources: List<WebSearchSource>,
    ) {
        val scopedSources = sources.filter { it.messageId == messageId }
        if (scopedSources.isEmpty()) return
        transactionProvider.runInTransaction {
            webSearchSourceDao.insertAll(
                scopedSources.map { source ->
                    SensitiveEntityFieldEncryptors.encrypt(source.toEntity(), healer)
                },
            )
        }
        triggerSync()
    }

    /**
     * Persists all message data atomically in a single transaction.
     * Updates model type, thinking timestamps, thinking content, content, pipeline step, and state.
     */
    suspend fun persistAllMessageData(params: PersistAllMessageDataParams) {
        val messageId = params.messageId
        val modelType = params.modelType
        val thinkingStartTime = params.thinkingStartTime
        val thinkingEndTime = params.thinkingEndTime
        val thinkingDuration = params.thinkingDuration
        val thinkingRaw = params.thinkingRaw
        val content = params.content
        val messageState = params.messageState
        val pipelineStep = params.pipelineStep
        val webSearchSources = params.webSearchSources
        val artifacts = params.artifacts
        val generatedMediaUris = params.generatedMediaUris
        val generatedMediaAssetIds = params.generatedMediaAssetIds
        val generatedMediaTypes = params.generatedMediaTypes
        val generatedMediaPrompts = params.generatedMediaPrompts
        val transcriptSegments = params.transcriptSegments
        val telemetry = params.telemetry
        val mediaUrisJson = encodeMediaListJson(generatedMediaUris)

        val mediaAssetIdsJson = encodeMediaListJson(generatedMediaAssetIds)

        val mediaTypesJson = encodeMediaListJson(generatedMediaTypes)

        val mediaPromptsJson = encodeMediaListJson(generatedMediaPrompts)

        transactionProvider.runInTransaction {
            messageDao.persistAllMessageData(
                buildMessagePersistPayload(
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
                    mediaUrisJson = mediaUrisJson,
                    mediaAssetIdsJson = mediaAssetIdsJson,
                    mediaTypesJson = mediaTypesJson,
                    mediaPromptsJson = mediaPromptsJson,
                ),
            )

            artifacts.forEach { artifact ->
                val documentEntity = documentEntityForPersist(messageId, artifact)
                if (documentEntity != null) {
                    documentDao.insertDocument(documentEntity)
                }
            }

            val segmentEntities =
                transcriptSegments.map { segment ->
                    SensitiveEntityFieldEncryptors.encrypt(
                        segment.toEntity(messageId, UUID.randomUUID().toString()),
                        healer,
                    )
                }
            messageTranscriptSegmentDao.replaceSegmentsForMessage(messageId, segmentEntities)

            messageInferenceTelemetryDao.replaceTelemetryForMessage(
                messageId = messageId.value,
                rows = telemetry.map(TurnTelemetry::toEntity),
            )
        }
        triggerSync()
    }
}
