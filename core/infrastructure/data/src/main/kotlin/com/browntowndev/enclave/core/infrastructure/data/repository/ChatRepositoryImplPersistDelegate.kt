package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.application.port.repository.PersistMessageDataRequest
import com.browntowndev.enclave.application.usecase.library.GetAttachedLibraryDocumentUseCase
import com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase
import com.browntowndev.enclave.application.usecase.library.LibraryIngestRequest
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessagePersistPayload
import com.browntowndev.enclave.core.infrastructure.data.mapper.chat.toEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.library.toDomain
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.infrastructure.data.security.PersistenceBoundary
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldRef
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.ThinkingData
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import java.util.UUID

/**
 * The delegate consumes the mapper's [PersistMessageDataRequest] directly:
 * one field-for-field type, so no second DTO-to-DTO reconstruction exists.
 */
internal typealias PersistAllMessageDataParams = PersistMessageDataRequest

private const val TAG: String = "ChatRepositoryImplPersistDelegate"

// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class ChatRepositoryImplPersistDelegate(
    private val messageDao: MessageDao,
    private val messageTranscriptSegmentDao: MessageTranscriptSegmentDao,
    private val webSearchSourceDao: WebSearchSourceDao,
    private val transactionProvider: com.browntowndev.enclave.application.port.repository.TransactionProviderPort,
    private val messageInferenceTelemetryDao: MessageInferenceTelemetryDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val triggerSync: () -> Unit,
    private val ingestLibraryItem: IngestLibraryItemUseCase,
    private val getAttachedLibraryDocument: GetAttachedLibraryDocumentUseCase,
    private val loggingPort: LoggingPort,
) {
    // ENC-943 (LongParameterList, 14 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    fun buildMessagePersistPayload(
        messageId: MessageId,
        modelType: ModelType,
        thinkingStartTime: Long,
        thinkingEndTime: Long,
        thinkingDuration: Int?,
        thinkingRaw: String?,
        content: String,
        messageState: MessageState,
        failureKind: String?,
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
            failureKind = failureKind,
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
        val mediaUrisJson = encodeMediaListJson(params.generatedMediaUris)
        val mediaAssetIdsJson = encodeMediaListJson(params.generatedMediaAssetIds)
        val mediaTypesJson = encodeMediaListJson(params.generatedMediaTypes)
        val mediaPromptsJson = encodeMediaListJson(params.generatedMediaPrompts)

        transactionProvider.runInTransaction {
            persistMessagePayload(params, mediaUrisJson, mediaAssetIdsJson, mediaTypesJson, mediaPromptsJson)
            replaceSegmentsAndTelemetry(params)
        }
        ingestArtifacts(params.messageId, params.artifacts)
        triggerSync()
    }

    /**
     * Persists a whole turn's terminal batch in one transaction (ENC-1194
     * slice C): every message payload, segment set, and telemetry set lands
     * together or not at all. Sync triggers once, after the commit.
     */
    suspend fun persistTurnMessages(paramsList: List<PersistAllMessageDataParams>) {
        if (paramsList.isEmpty()) return
        val prepared =
            paramsList.map { params ->
                PreparedPersist(
                    params = params,
                    mediaUrisJson = encodeMediaListJson(params.generatedMediaUris),
                    mediaAssetIdsJson = encodeMediaListJson(params.generatedMediaAssetIds),
                    mediaTypesJson = encodeMediaListJson(params.generatedMediaTypes),
                    mediaPromptsJson = encodeMediaListJson(params.generatedMediaPrompts),
                )
            }
        transactionProvider.runInTransaction {
            prepared.forEach { preparedParams ->
                persistMessagePayload(
                    preparedParams.params,
                    preparedParams.mediaUrisJson,
                    preparedParams.mediaAssetIdsJson,
                    preparedParams.mediaTypesJson,
                    preparedParams.mediaPromptsJson,
                )
                replaceSegmentsAndTelemetry(preparedParams.params)
            }
        }
        prepared.forEach { ingestArtifacts(it.params.messageId, it.params.artifacts) }
        triggerSync()
    }

    /**
     * Kept-document ingest (ENC-1090) runs after the message transaction
     * commits: preview rendering must not hold it open, and item creation
     * is owned by [IngestLibraryItemUseCase] alone. Best-effort per
     * artifact: one bad artifact never fails the persisted message.
     */
    private suspend fun ingestArtifacts(
        messageId: com.browntowndev.enclave.domain.model.chat.MessageId,
        artifacts: List<com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest>,
    ) {
        // ENC-1093: a document generated in a chat with an attached Library
        // document replaces that item in place (same id, folder/pins/state
        // carry over); ingest owns the identity decision.
        val chatId = messageDao.getMessageChatIdById(messageId)
        var pendingReplacesId = chatId?.let { getAttachedLibraryDocument(it)?.id }
        artifacts.forEach { artifact ->
            try {
                val ingested =
                    ingestLibraryItem(
                        LibraryIngestRequest(
                            id = artifact.artifactId,
                            replacesItemId = pendingReplacesId,
                            title = artifact.title,
                            mimeType = LibraryMimeResolver.mimeTypeForArtifactFormat(artifact.targetFormat),
                            segment = com.browntowndev.enclave.domain.model.library.LibrarySegment.DOCUMENTS,
                            provenance =
                                com.browntowndev.enclave.domain.model.library.LibraryProvenance(
                                    sourceKind = com.browntowndev.enclave.domain.model.library.LibrarySourceKind.DOCGEN,
                                    chatId = if (pendingReplacesId != null) chatId else null,
                                    messageId = messageId,
                                ),
                            documentJson = artifact.content,
                            targetFormat = artifact.targetFormat,
                        ),
                    )
                // ENC-1093: only the first written artifact replaces the
                // attached item; later artifacts mint their own items.
                if (ingested != null && artifact.content.isNotBlank()) pendingReplacesId = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (failure: Throwable) {
                // The message already committed: record the lost kept file at
                // this boundary instead of failing the saved turn (ENC-1090).
                loggingPort.error(
                    TAG,
                    "Kept-document ingest failed for artifact ${artifact.artifactId}; message stays saved without its Library row",
                    failure,
                )
            }
        }
    }

    private data class PreparedPersist(
        val params: PersistAllMessageDataParams,
        val mediaUrisJson: String?,
        val mediaAssetIdsJson: String?,
        val mediaTypesJson: String?,
        val mediaPromptsJson: String?,
    )

    private suspend fun persistMessagePayload(
        params: PersistAllMessageDataParams,
        mediaUrisJson: String?,
        mediaAssetIdsJson: String?,
        mediaTypesJson: String?,
        mediaPromptsJson: String?,
    ) {
        messageDao.persistAllMessageData(
            buildMessagePersistPayload(
                messageId = params.messageId,
                modelType = params.modelType,
                thinkingStartTime = params.thinkingStartTime,
                thinkingEndTime = params.thinkingEndTime,
                thinkingDuration = params.thinkingDuration,
                thinkingRaw = params.thinkingRaw,
                content = params.content,
                messageState = params.messageState,
                failureKind = params.failureKind,
                pipelineStep = params.pipelineStep,
                webSearchSources = params.webSearchSources,
                mediaUrisJson = mediaUrisJson,
                mediaAssetIdsJson = mediaAssetIdsJson,
                mediaTypesJson = mediaTypesJson,
                mediaPromptsJson = mediaPromptsJson,
            ),
        )
    }

    private suspend fun replaceSegmentsAndTelemetry(params: PersistAllMessageDataParams) {
        // ENC-1210 (F2): the mapper returns null for UserSteer segments — the
        // steer store already persisted the consumed row at consume time and
        // segment replace never deletes USER_STEER rows. mapNotNull therefore
        // writes no second row for a steer, so the ordinal cannot duplicate.
        val segmentEntities =
            params.transcriptSegments.mapNotNull { segment ->
                segment
                    .toEntity(params.messageId, UUID.randomUUID().toString())
                    ?.let { entity -> SensitiveEntityFieldEncryptors.encrypt(entity, healer) }
            }
        messageTranscriptSegmentDao.replaceSegmentsForMessage(params.messageId, segmentEntities)
        messageInferenceTelemetryDao.replaceTelemetryForMessage(
            messageId = params.messageId.value,
            rows = params.telemetry.map(TurnTelemetry::toEntity),
        )
    }
}
