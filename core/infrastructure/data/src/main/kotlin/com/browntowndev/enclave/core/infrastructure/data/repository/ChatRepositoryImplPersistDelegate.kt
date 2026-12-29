package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.application.port.repository.PersistMessageDataRequest
import com.browntowndev.enclave.application.usecase.library.GenerateLibraryPreviewUseCase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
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
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import java.util.UUID

/**
 * The delegate consumes the mapper's [PersistMessageDataRequest] directly:
 * one field-for-field type, so no second DTO-to-DTO reconstruction exists.
 */
internal typealias PersistAllMessageDataParams = PersistMessageDataRequest

// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class ChatRepositoryImplPersistDelegate(
    private val messageDao: MessageDao,
    private val messageTranscriptSegmentDao: MessageTranscriptSegmentDao,
    private val webSearchSourceDao: WebSearchSourceDao,
    private val libraryItemDao: LibraryItemDao,
    private val transactionProvider: com.browntowndev.enclave.application.port.repository.TransactionProviderPort,
    private val messageInferenceTelemetryDao: MessageInferenceTelemetryDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val triggerSync: () -> Unit,
    private val generateLibraryPreview: GenerateLibraryPreviewUseCase,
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

    private suspend fun previousPreviewFields(artifactId: String): Pair<String?, String?>? {
        val existing = libraryItemDao.getItemById(artifactId) ?: return null
        val decrypted =
            try {
                SensitiveEntityFieldEncryptors.decrypt(existing, healer, null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                return null
            }
        return decrypted.previewUri to decrypted.extractedText
    }

    suspend fun documentEntityForPersist(
        messageId: MessageId,
        artifact: com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest,
    ): LibraryItemEntity? {
        if (artifact.content.isBlank()) {
            val existing = libraryItemDao.getItemById(artifact.artifactId) ?: return null
            return existing.takeIf { document ->
                (document.documentJson?.length ?: 0) <= ChatRepositoryImpl.PRESERVED_BLANK_ARTIFACT_REINSERT_MAX_CHARS
            }
        }
        val now = System.currentTimeMillis()
        // Carry the previously generated preview across a REPLACE reinsert so a
        // regeneration failure cannot wipe a good asset (ENC-1089 review).
        val previousPreview = previousPreviewFields(artifact.artifactId)
        return SensitiveEntityFieldEncryptors.encrypt(
            LibraryItemEntity(
                id = artifact.artifactId,
                title = artifact.title,
                mimeType = LibraryMimeResolver.mimeTypeForArtifactFormat(artifact.targetFormat),
                segment = "DOCUMENTS",
                createdAt = now,
                modifiedAt = now,
                sourceKind = "DOCGEN",
                messageId = messageId,
                syncStatus = "LOCAL_ONLY",
                documentJson = artifact.content,
                author = null,
                targetFormat = artifact.targetFormat,
                pendingSync = 1,
                previewUri = previousPreview?.first,
                extractedText = previousPreview?.second,
                updatedAt = now,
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
        val mediaUrisJson = encodeMediaListJson(params.generatedMediaUris)
        val mediaAssetIdsJson = encodeMediaListJson(params.generatedMediaAssetIds)
        val mediaTypesJson = encodeMediaListJson(params.generatedMediaTypes)
        val mediaPromptsJson = encodeMediaListJson(params.generatedMediaPrompts)

        transactionProvider.runInTransaction {
            persistMessagePayload(params, mediaUrisJson, mediaAssetIdsJson, mediaTypesJson, mediaPromptsJson)
            replaceSegmentsAndTelemetry(params)
        }
        generatePreviewsForArtifacts(params.artifacts)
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
        prepared.forEach { generatePreviewsForArtifacts(it.params.artifacts) }
        triggerSync()
    }

    /**
     * Ingest previews (ENC-1089) run after the persist transaction commits:
     * rendering (PDF/WebView) must not hold the Room transaction open. A
     * preview failure never fails the persist; the card degrades to its tile.
     */
    private suspend fun generatePreviewsForArtifacts(
        artifacts: List<com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest>,
    ) {
        artifacts
            .filter { artifact -> artifact.content.isNotBlank() }
            .forEach { artifact ->
                generateLibraryPreviewForItemId(
                    dao = libraryItemDao,
                    healer = healer,
                    generatePreview = generateLibraryPreview,
                    itemId = artifact.artifactId,
                )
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
        params.artifacts.forEach { artifact ->
            val documentEntity = documentEntityForPersist(params.messageId, artifact)
            if (documentEntity != null) {
                libraryItemDao.insertItem(documentEntity)
            }
        }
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
