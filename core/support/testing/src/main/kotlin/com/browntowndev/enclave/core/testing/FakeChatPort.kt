package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.persistedMessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.ThinkingData
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.browntowndev.enclave.application.port.repository.ChatPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.util.Date
import java.util.UUID

/**
 * In-memory [ChatPort] fake (ENC-28). Chats and messages live in StateFlows so
 * collectors see updates exactly as with the Room-backed implementation. Chat-level
 * operations (pin, delete, rename, search) carry real semantics; message-content
 * mutators update the stored message. Invocation lists are recorded for assertions.
 */
// ENC-1436 (TooManyFunctions): Test fake mirrors ChatPort method-for-method; splitting scatters the substituted surface.
@Suppress("TooManyFunctions")
class FakeChatPort(
    initialChats: List<Chat> = emptyList(),
) : ChatPort {
    private val chatsState = MutableStateFlow(initialChats)
    private val messagesState = MutableStateFlow<List<Message>>(emptyList())

    /** When set, [getAllChats] returns a flow that fails with this error (E1-style tests). */
    var getAllChatsFailure: Throwable? = null

    /** When set, [deleteChat] throws this error instead of deleting. */
    var deleteFailure: Throwable? = null

    val togglePinCalls = mutableListOf<ChatId>()
    val deleteCalls = mutableListOf<ChatId>()
    val renameCalls = mutableListOf<Pair<ChatId, String>>()
    val searchQueries = mutableListOf<String>()

    fun seedChats(chats: List<Chat>) {
        chatsState.value = chats
    }

    fun setChats(chats: List<Chat>) {
        chatsState.value = chats
    }

    fun seedMessages(messages: List<Message>) {
        messagesState.value = messages
    }

    fun chats(): List<Chat> = chatsState.value

    fun messages(): List<Message> = messagesState.value

    override fun getAllChats(): Flow<List<Chat>> {
        val failure = getAllChatsFailure
        return if (failure != null) {
            flow { throw failure }
        } else {
            chatsState.asStateFlow()
        }
    }

    /** When set, [togglePinStatus] records the call then throws this (ENC-28). */
    var togglePinFailure: Throwable? = null

    override suspend fun togglePinStatus(chatId: ChatId) {
        togglePinCalls += chatId
        togglePinFailure?.let { throw it }
        val chat = chatsState.value.firstOrNull { it.id == chatId }
            ?: throw IllegalArgumentException("Chat not found")
        chatsState.value = chatsState.value.map {
            if (it.id == chatId) it.copy(pinned = !chat.pinned) else it
        }
    }

    /** Recorded getMessagesForChat chat ids (ENC-28). */
    val getMessagesForChatCalls = mutableListOf<ChatId>()

    /** Optional per-chat flow overrides for [getMessagesForChat] (ENC-28); absent = state-backed. */
    val messagesForChatOverrides = mutableMapOf<ChatId, Flow<List<Message>>>()

    override fun getMessagesForChat(chatId: ChatId): Flow<List<Message>> {
        getMessagesForChatCalls += chatId
        messagesForChatOverrides[chatId]?.let { return it }
        return messagesState.map { all -> all.filter { it.chatId == chatId } }
    }

    private fun updateMessage(messageId: MessageId, transform: (Message) -> Message) {
        messagesState.value = messagesState.value.map {
            if (it.id == messageId) transform(it) else it
        }
    }

    /** Recorded updateMessageState calls (ENC-28). */
    val updateMessageStateCalls = mutableListOf<Pair<MessageId, MessageState>>()

    /** Optional suspend hook run inside [updateMessageState] after the write lands. */
    var updateMessageStateHook: (suspend (MessageId, MessageState) -> Unit)? = null

    /** Recorded failure-kind codes parallel to [updateMessageStateCalls] (slice G). */
    val updateMessageStateFailureKinds = mutableListOf<String?>()

    override suspend fun updateMessageState(
        messageId: MessageId,
        messageState: MessageState,
        failureKind: String?, failureCorrelationId: String?,
    ) {
        updateMessageStateCalls += messageId to messageState
        updateMessageStateFailureKinds += failureKind
        updateMessage(messageId) { it.copy(messageState = messageState, failureKind = failureKind,
            failureCorrelationId = failureCorrelationId) }
        updateMessageStateHook?.invoke(messageId, messageState)
    }

    /** Recorded updateMessageContent calls (ENC-28). */
    val updateMessageContentCalls = mutableListOf<Pair<MessageId, String>>()

    override suspend fun updateMessageContent(messageId: MessageId, content: String) {
        updateMessageContentCalls += messageId to content
        updateMessage(messageId) { it.copy(content = it.content.copy(text = content)) }
    }

    override suspend fun appendMessageContent(messageId: MessageId, content: String) {
        updateMessage(messageId) { it.copy(content = it.content.copy(text = it.content.text + content)) }
    }

    override suspend fun setThinkingStartTime(messageId: MessageId) {
        updateMessage(messageId) { it.copy(thinkingStartTime = System.currentTimeMillis()) }
    }

    override suspend fun setThinkingEndTime(messageId: MessageId) {
        updateMessage(messageId) { it.copy(thinkingEndTime = System.currentTimeMillis()) }
    }

    override suspend fun appendThinkingRaw(messageId: MessageId, thinkingText: String) {
        updateMessage(messageId) { it.copy(thinkingRaw = (it.thinkingRaw.orEmpty()) + thinkingText) }
    }

    override suspend fun clearThinking(messageId: MessageId) {
        updateMessage(messageId) {
            it.copy(thinkingRaw = null, thinkingStartTime = null, thinkingEndTime = null, thinkingDurationSeconds = null)
        }
    }

    override suspend fun updateMessageModelType(messageId: MessageId, modelType: ModelType) {
        updateMessage(messageId) { it.copy(modelType = modelType) }
    }

    /** When set, [createChat] returns this id instead of the chat's own id. */
    var createChatResultOverride: ChatId? = null

    override suspend fun createChat(chat: Chat, scheduleCloudSync: Boolean): ChatId {
        chatsState.value = chatsState.value + chat
        return createChatResultOverride ?: chat.id
    }

    override suspend fun saveAssistantMessage(messageId: MessageId, content: String, thinkingData: ThinkingData?) {
        updateMessage(messageId) {
            it.copy(
                content = it.content.copy(text = content),
                thinkingRaw = thinkingData?.rawFullThought ?: it.thinkingRaw,
                messageState = MessageState.COMPLETE,
            )
        }
    }

    /** One recorded [createAssistantMessage] invocation (ENC-28). */
    data class CreateAssistantMessageCall(
        val chatId: ChatId,
        val userMessageId: MessageId,
        val modelType: ModelType,
        val pipelineStep: PipelineStep?,
    )

    /** Every [createAssistantMessage] call, in call order (ENC-28). */
    val createAssistantMessageCalls = mutableListOf<CreateAssistantMessageCall>()

    /** Optional deterministic ids for [createAssistantMessage], keyed by model type (ENC-28). */
    val assistantMessageIdsByModelType = mutableMapOf<ModelType, MessageId>()

    override suspend fun createAssistantMessage(
        chatId: ChatId,
        userMessageId: MessageId,
        modelType: ModelType,
        pipelineStep: PipelineStep?,
    ): MessageId {
        createAssistantMessageCalls += CreateAssistantMessageCall(chatId, userMessageId, modelType, pipelineStep)
        val id = assistantMessageIdsByModelType[modelType] ?: MessageId(UUID.randomUUID().toString())
        messagesState.value = messagesState.value +
            Message(
                id = id,
                chatId = chatId,
                content = Content(text = "", pipelineStep = pipelineStep),
                role = Role.ASSISTANT,
                messageState = MessageState.PROCESSING,
                createdAt = System.currentTimeMillis(),
                modelType = modelType,
            )
        return id
    }

    /** Every [persistWebSearchSources] call, recorded for assertions (ENC-28). */
    val persistWebSearchSourcesCalls = mutableListOf<Pair<MessageId, List<WebSearchSource>>>()

    override suspend fun persistWebSearchSources(messageId: MessageId, sources: List<WebSearchSource>) {
        persistWebSearchSourcesCalls += messageId to sources
        updateMessage(messageId) {
            it.copy(content = it.content.copy(webSearchSources = sources), webSearchSources = sources)
        }
    }

    /** Every persistAllMessageData call, recorded for assertions (ENC-28). */
    data class PersistedMessageData(
        val messageId: MessageId,
        val content: String,
        val messageState: MessageState,
        val failureKind: String? = null,
    )

    val persistAllMessageDataCalls = mutableListOf<PersistedMessageData>()

    /** [WebSearchSource]s of each [persistAllMessageData] call, parallel to [persistAllMessageDataCalls] (ENC-28). */
    val persistAllMessageDataSources = mutableListOf<List<WebSearchSource>>()

    /** Transcript segments of each [persistAllMessageData] call, parallel to [persistAllMessageDataCalls] (ENC-28). */
    val persistAllMessageDataSegments = mutableListOf<List<MessageTranscriptSegment>>()

    /** Telemetry row lists passed to [persistAllMessageData], in call order (ENC-28). */
    val persistAllMessageDataTelemetryCalls = mutableListOf<List<TurnTelemetry>>()

    /** Model types of each [persistAllMessageData] call, parallel to [persistAllMessageDataCalls] (ENC-28). */
    val persistAllMessageDataModelTypes = mutableListOf<ModelType>()

    /** Thinking-raw values of each [persistAllMessageData] call, parallel to [persistAllMessageDataCalls] (ENC-28). */
    val persistAllMessageDataThinkingRaw = mutableListOf<String?>()

    /** Artifacts of each [persistAllMessageData] call, parallel to [persistAllMessageDataCalls] (ENC-28). */
    val persistAllMessageDataArtifacts =
        mutableListOf<List<com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest>>()

    /** Generated media URIs of each [persistAllMessageData] call, parallel to [persistAllMessageDataCalls] (ENC-28). */
    val persistAllMessageDataGeneratedMediaUris = mutableListOf<List<String>>()

    /** When set, [persistAllMessageData] records the call then throws this (ENC-274). */
    var persistAllMessageDataFailure: Throwable? = null

    override suspend fun persistAllMessageData(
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
        generatedMediaUris: List<String>,
        generatedMediaAssetIds: List<String>,
        generatedMediaTypes: List<String>,
        generatedMediaPrompts: List<String>,
        transcriptSegments: List<MessageTranscriptSegment>,
        telemetry: List<TurnTelemetry>,
        failureKind: String?,
        failureCorrelationId: String?,
    ) {
        persistAllMessageDataCalls += PersistedMessageData(messageId, content, messageState, failureKind)
        persistAllMessageDataSources += webSearchSources
        persistAllMessageDataSegments += transcriptSegments
        persistAllMessageDataTelemetryCalls += telemetry
        persistAllMessageDataModelTypes += modelType
        persistAllMessageDataThinkingRaw += thinkingRaw
        persistAllMessageDataGeneratedMediaUris += generatedMediaUris
        persistAllMessageDataFailure?.let { throw it }
        updateMessage(messageId) {
            it.copy(
                content = Content(
                    text = content,
                    pipelineStep = pipelineStep,
                    webSearchSources = webSearchSources,
                    generatedMediaUris = generatedMediaUris,
                    generatedMediaAssetIds = generatedMediaAssetIds,
                    generatedMediaTypes = generatedMediaTypes,
                    generatedMediaPrompts = generatedMediaPrompts,
                ),
                modelType = modelType,
                thinkingStartTime = thinkingStartTime,
                thinkingEndTime = thinkingEndTime,
                thinkingDurationSeconds = thinkingDuration?.toLong(),
                thinkingRaw = thinkingRaw,
                messageState = messageState,
                failureKind = failureKind,
                failureCorrelationId = failureCorrelationId,
                webSearchSources = webSearchSources,
            )
        }
    }

    /** Every [persistTurnMessages] call (whole-turn terminal writes), in call order. */
    val persistTurnMessagesCalls = mutableListOf<List<MessageSnapshot>>()

    /** When set, [persistTurnMessages] records the call then throws this. */
    var persistTurnMessagesFailure: Throwable? = null

    /**
     * Optional suspend hook run inside [persistTurnMessages] after the call
     * is recorded, before the store writes land. Lets a test interleave work
     * (for example a session fence) while a terminal persist is in flight.
     */
    var persistTurnMessagesHook: (suspend () -> Unit)? = null

    override suspend fun persistTurnMessages(
        messages: List<MessageSnapshot>,
    ) {
        persistTurnMessagesCalls += messages
        persistTurnMessagesHook?.invoke()
        persistTurnMessagesFailure?.let { throw it }
        messages.forEach { snapshot ->
            // Insert-or-replace, mirroring how persistAllMessageData recording
            // always lands: an unseen message id inserts a row built from the
            // snapshot, a known id replaces its stored fields.
            if (messagesState.value.any { it.id == snapshot.messageId }) {
                updateMessage(snapshot.messageId) { it.fromSnapshot(snapshot) }
            } else {
                messagesState.value = messagesState.value + Message(
                    id = snapshot.messageId,
                    chatId = null,
                    content = snapshot.contentValue(),
                    role = Role.ASSISTANT,
                    messageState = snapshot.persistedStateForFake(),
                    failureKind = snapshot.failureKindCode ?: snapshot.failureKind?.name,
                    failureCorrelationId = snapshot.failureCorrelationId.takeIf { snapshot.persistedStateForFake() == MessageState.FAILED },
                    modelType = snapshot.modelType,
                    thinkingStartTime = snapshot.thinkingStartTime,
                    thinkingEndTime = snapshot.thinkingEndTime,
                    thinkingDurationSeconds = snapshot.thinkingDurationSeconds,
                    thinkingRaw = snapshot.thinkingRaw.ifBlank { null },
                    webSearchSources = snapshot.webSearchSources,
                    transcriptSegments = snapshot.transcriptSegments,
                )
            }
        }
    }

    private fun Message.fromSnapshot(snapshot: MessageSnapshot): Message =
        copy(
            content = snapshot.contentValue(),
            modelType = snapshot.modelType,
            thinkingStartTime = snapshot.thinkingStartTime,
            thinkingEndTime = snapshot.thinkingEndTime,
            thinkingDurationSeconds = snapshot.thinkingDurationSeconds,
            thinkingRaw = snapshot.thinkingRaw.ifBlank { null },
            messageState = snapshot.persistedStateForFake(),
            failureKind = snapshot.failureKindCode ?: snapshot.failureKind?.name,
            failureCorrelationId = snapshot.failureCorrelationId.takeIf { snapshot.persistedStateForFake() == MessageState.FAILED },
            webSearchSources = snapshot.webSearchSources,
            transcriptSegments = snapshot.transcriptSegments,
        )

    // Mirrors the production persist-point derivation (MessagePersistenceMapper):
    // a stamped terminal outcome owns the durable state; NotSaved stays PROCESSING.
    private fun MessageSnapshot.persistedStateForFake(): MessageState {
        val phase = turnPhase
        return if (phase is com.browntowndev.enclave.domain.model.chat.TurnPhase.Terminal) {
            phase.outcome.persistedMessageState()
        } else {
            messageState
        }
    }

    // Mirrors the production delegate: persistTurnMessages stores content
    // sanitized through MessagePersistenceMapper.fromSnapshot.
    private fun MessageSnapshot.contentValue(): Content =
        Content(
            text = com.browntowndev.enclave.application.port.repository.MessagePersistenceMapper
                .sanitizePersistedContent(content),
            pipelineStep = pipelineStep,
            webSearchSources = webSearchSources,
            generatedMediaUris = generatedMediaUris,
            generatedMediaAssetIds = generatedMediaAssetIds,
            generatedMediaTypes = generatedMediaTypes,
            generatedMediaPrompts = generatedMediaPrompts,
        )

    override suspend fun deleteChat(chatId: ChatId) {
        deleteFailure?.let { throw it }
        deleteCalls += chatId
        chatsState.value = chatsState.value.filterNot { it.id == chatId }
        messagesState.value = messagesState.value.filterNot { it.chatId == chatId }
    }

    override suspend fun deleteAllChats() {
        chatsState.value = emptyList()
        messagesState.value = emptyList()
    }

    override suspend fun renameChat(chatId: ChatId, newName: String) {
        renameCalls += chatId to newName
        chatsState.value = chatsState.value.map {
            if (it.id == chatId) it.copy(name = newName, lastModified = Date()) else it
        }
    }

    override fun searchChats(query: String, messageIds: List<MessageId>): Flow<List<Chat>> {
        searchQueries += query
        val matchingChatIds = messagesState.value
            .filter { it.id in messageIds }
            .mapNotNull { it.chatId }
            .toSet()
        return chatsState.map { chats ->
            chats.filter { chat ->
                chat.id in matchingChatIds || chat.name.contains(query, ignoreCase = true)
            }
        }
    }

    override suspend fun getChatsByIds(ids: List<ChatId>): Map<ChatId, Chat> =
        chatsState.value.filter { it.id in ids }.associateBy { it.id }

    /** Every [markWebSearchSourcesExtracted] call, recorded for assertions (ENC-28). */
    val markWebSearchSourcesExtractedCalls = mutableListOf<List<String>>()

    /** When set, [markWebSearchSourcesExtracted] records the call then throws this (ENC-272). */
    var markWebSearchSourcesExtractedFailure: Throwable? = null

    override suspend fun markWebSearchSourcesExtracted(urls: List<String>) {
        markWebSearchSourcesExtractedCalls += urls
        markWebSearchSourcesExtractedFailure?.let { throw it }
    }

    override suspend fun markWebSearchSourceExtracted(url: String) = Unit
}
