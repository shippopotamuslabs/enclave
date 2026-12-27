package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelConfigurationPolicy
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Candidate active-turn resolution inputs for one merged message list. */
data class ActiveTurnCandidate(
    val chatId: ChatId?,
    val messages: List<Message>,
    val key: ActiveChatTurnKey?,
)

/** Latest observed active-turn snapshot and the key it belongs to. */
data class ActiveTurnSnapshotState(
    val key: ActiveChatTurnKey?,
    val snapshot: AccumulatedMessages?,
)

/**
 * Composed chat-session read-model flows (ENC-525): settings, messages
 * merged with the optimistic user message, the retained active-turn
 * key, its snapshot observation state, model display names, and
 * TTS/live-voice assignment flags. Presentation/input delegate flows
 * stay in the feature ViewModel, which combines these with them.
 */
data class ChatSessionFlows(
    val settings: Flow<SettingsData>,
    val activeChatId: Flow<ChatId?>,
    val dbMessages: SharedFlow<List<Message>>,
    val mergedDbMessages: SharedFlow<List<Message>>,
    val activeTurnKey: StateFlow<ActiveChatTurnKey?>,
    val snapshotObserveKey: SharedFlow<ActiveChatTurnKey?>,
    val snapshotStates: StateFlow<ActiveTurnSnapshotState>,
    val modelDisplayNames: StateFlow<Map<ModelType, ModelDisplayNameResult>>,
    val hasConfiguredChatModel: Flow<Boolean>,
    val hasTtsProviderAssigned: Flow<Boolean>,
    val hasLiveVoiceProviderAssigned: Flow<Boolean>,
)

/**
 * Application-layer chat session interactor (ENC-525).
 *
 * Owns the session flow graph the chat ViewModel previously composed
 * inline: navigation/session chat id resolution, db message
 * observation merged with the optimistic user message, retained
 * active-turn key resolution, and snapshot observation. The caller
 * supplies the scope and the presentation-owned input flows
 * (navigation chat id, orchestrator session flows) plus a debug-log
 * sink, mirroring the StudioGenerationSession observer pattern.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class ChatSessionInteractor
    @Inject
    constructor(
        private val chatUseCases: ChatUseCases,
        private val settingsUseCases: SettingsUseCases,
        private val observeActiveChatTurnSnapshot: ObserveActiveChatTurnSnapshotUseCase,
        private val getModelDisplayNameUseCase: GetModelDisplayNameUseCase,
    ) {
        private val mergeDbMessagesWithOptimisticUseCase = MergeDbMessagesWithOptimisticUseCase()

        // ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        fun sessionFlows(
            scope: CoroutineScope,
            navigationChatId: Flow<ChatId?>,
            sessionChatId: Flow<ChatId?>,
            optimisticUserMessage: Flow<Message?>,
            requestedTurnKey: Flow<ActiveChatTurnKey?>,
            acknowledgedTurnKeys: Flow<Set<ActiveChatTurnKey>>,
            debugLog: (tag: String, message: String) -> Unit = { _, _ -> },
        ): ChatSessionFlows {
            val defaultModels = settingsUseCases.assignments.getDefaultModels()
            val assignmentFlows =
                buildModelAssignmentFlows(
                    scope = scope,
                    defaultModels = defaultModels,
                )

            val messageFlows =
                buildMessageFlows(
                    scope = scope,
                    navigationChatId = navigationChatId,
                    sessionChatId = sessionChatId,
                    optimisticUserMessage = optimisticUserMessage,
                )

            val activeTurnKey =
                activeTurnKeyFlow(
                    scope = scope,
                    activeChatId = messageFlows.activeChatId,
                    mergedDbMessages = messageFlows.mergedDbMessages,
                    requestedTurnKey = requestedTurnKey,
                    acknowledgedTurnKeys = acknowledgedTurnKeys,
                )

            val snapshotObserveKey =
                snapshotObserveKeyFlow(
                    scope = scope,
                    mergedDbMessages = messageFlows.mergedDbMessages,
                    activeChatId = messageFlows.activeChatId,
                    requestedTurnKey = requestedTurnKey,
                    acknowledgedTurnKeys = acknowledgedTurnKeys,
                    activeTurnKey = activeTurnKey,
                    debugLog = debugLog,
                )

            val snapshotStates = observeSnapshotStates(scope, snapshotObserveKey, debugLog)

            return ChatSessionFlows(
                settings = settingsUseCases.getSettings(),
                activeChatId = messageFlows.activeChatId,
                dbMessages = messageFlows.dbMessages,
                mergedDbMessages = messageFlows.mergedDbMessages,
                activeTurnKey = activeTurnKey,
                snapshotObserveKey = snapshotObserveKey,
                snapshotStates = snapshotStates,
                modelDisplayNames = assignmentFlows.modelDisplayNames,
                hasConfiguredChatModel = assignmentFlows.hasConfiguredChatModel,
                hasTtsProviderAssigned = assignmentFlows.hasTtsProviderAssigned,
                hasLiveVoiceProviderAssigned = assignmentFlows.hasLiveVoiceProviderAssigned,
            )
        }

        private class ModelAssignmentFlows(
            val modelDisplayNames: StateFlow<Map<ModelType, ModelDisplayNameResult>>,
            val hasConfiguredChatModel: Flow<Boolean>,
            val hasTtsProviderAssigned: Flow<Boolean>,
            val hasLiveVoiceProviderAssigned: Flow<Boolean>,
        )

        private class MessageFlows(
            val activeChatId: Flow<ChatId?>,
            val dbMessages: SharedFlow<List<Message>>,
            val mergedDbMessages: SharedFlow<List<Message>>,
        )

        private fun buildModelAssignmentFlows(
            scope: CoroutineScope,
            defaultModels: Flow<List<DefaultModelAssignment>>,
        ): ModelAssignmentFlows {
            val modelDisplayNames =
                modelDisplayNamesFlow(
                    scope = scope,
                    defaultModels = defaultModels,
                )
            val hasConfiguredChatModel =
                defaultModels
                    .map(ChatModelConfigurationPolicy::hasConfiguredChatModel)
                    .distinctUntilChanged()

            val hasTtsProviderAssigned =
                providerAssignedFlow(ModelType.TTS)
            val hasLiveVoiceProviderAssigned =
                providerAssignedFlow(ModelType.LIVE_VOICE)
            return ModelAssignmentFlows(
                modelDisplayNames = modelDisplayNames,
                hasConfiguredChatModel = hasConfiguredChatModel,
                hasTtsProviderAssigned = hasTtsProviderAssigned,
                hasLiveVoiceProviderAssigned = hasLiveVoiceProviderAssigned,
            )
        }

        private fun buildMessageFlows(
            scope: CoroutineScope,
            navigationChatId: Flow<ChatId?>,
            sessionChatId: Flow<ChatId?>,
            optimisticUserMessage: Flow<Message?>,
        ): MessageFlows {
            val activeChatId =
                combine(navigationChatId, sessionChatId) { navigationId, sessionId ->
                    navigationId ?: sessionId
                }.distinctUntilChanged()

            val dbMessages =
                dbMessagesFlow(
                    scope = scope,
                    activeChatId = activeChatId,
                )

            val mergedDbMessages =
                mergedDbMessagesFlow(
                    scope = scope,
                    dbMessages = dbMessages,
                    optimisticUserMessage = optimisticUserMessage,
                )
            return MessageFlows(
                activeChatId = activeChatId,
                dbMessages = dbMessages,
                mergedDbMessages = mergedDbMessages,
            )
        }

        private fun modelDisplayNamesFlow(
            scope: CoroutineScope,
            defaultModels: Flow<List<DefaultModelAssignment>>,
        ): StateFlow<Map<ModelType, ModelDisplayNameResult>> =
            defaultModels
                .mapLatest {
                    ModelType.entries.associateWith { type ->
                        runCatching { getModelDisplayNameUseCase(type) }
                            .getOrElse { error ->
                                if (error is CancellationException) throw error
                                ModelDisplayNameResult.DecryptFailed
                            }
                    }
                }.stateIn(
                    scope = scope,
                    started = SharingStarted.Eagerly,
                    initialValue = emptyMap(),
                )

        private fun dbMessagesFlow(
            scope: CoroutineScope,
            activeChatId: Flow<ChatId?>,
        ): SharedFlow<List<Message>> =
            activeChatId
                .flatMapLatest { id: ChatId? ->
                    if (id == null) {
                        flowOf(emptyList())
                    } else {
                        chatUseCases.getChat(id)
                    }
                }.distinctUntilChangedBy { messages -> messages.dbMessagesFingerprint() }
                .shareIn(
                    scope = scope,
                    started = SharingStarted.Eagerly,
                    replay = 1,
                )

        private fun mergedDbMessagesFlow(
            scope: CoroutineScope,
            dbMessages: SharedFlow<List<Message>>,
            optimisticUserMessage: Flow<Message?>,
        ): SharedFlow<List<Message>> =
            combine(dbMessages, optimisticUserMessage) { dbMessagesList, optimistic ->
                when {
                    optimistic == null -> dbMessagesList
                    dbMessagesList.any { it.id == optimistic.id } -> dbMessagesList
                    else ->
                        mergeDbMessagesWithOptimisticUseCase(
                            dbMessages = dbMessagesList,
                            optimisticUserMessage = optimistic,
                        )
                }
            }.distinctUntilChangedBy { messages -> messages.dbMessagesFingerprint() }
                .shareIn(
                    scope = scope,
                    started = SharingStarted.Eagerly,
                    replay = 1,
                )

        private fun activeTurnKeyFlow(
            scope: CoroutineScope,
            activeChatId: Flow<ChatId?>,
            mergedDbMessages: SharedFlow<List<Message>>,
            requestedTurnKey: Flow<ActiveChatTurnKey?>,
            acknowledgedTurnKeys: Flow<Set<ActiveChatTurnKey>>,
        ): StateFlow<ActiveChatTurnKey?> {
            val activeTurnCandidate =
                combine(activeChatId, mergedDbMessages, requestedTurnKey) { chatId, messages, requested ->
                    ActiveTurnCandidate(
                        chatId = chatId,
                        messages = messages,
                        key = resolveTurnCandidateKey(chatId, messages, requested),
                    )
                }

            return combine(activeTurnCandidate, acknowledgedTurnKeys) { candidate, acknowledgedKeys ->
                candidate to acknowledgedKeys
            }.scan(null as ActiveChatTurnKey?) { currentKey, (candidate, acknowledgedKeys) ->
                advanceRetainedTurnKey(
                    currentKey,
                    RetainedTurnCandidate(candidate.chatId, candidate.messages, candidate.key),
                    acknowledgedKeys,
                )
            }.distinctUntilChanged()
                .stateIn(
                    scope = scope,
                    started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                    initialValue = null,
                )
        }

        // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        private fun snapshotObserveKeyFlow(
            scope: CoroutineScope,
            mergedDbMessages: SharedFlow<List<Message>>,
            activeChatId: Flow<ChatId?>,
            requestedTurnKey: Flow<ActiveChatTurnKey?>,
            acknowledgedTurnKeys: Flow<Set<ActiveChatTurnKey>>,
            activeTurnKey: StateFlow<ActiveChatTurnKey?>,
            debugLog: (tag: String, message: String) -> Unit,
        ): SharedFlow<ActiveChatTurnKey?> =
            combine(
                mergedDbMessages,
                activeChatId,
                requestedTurnKey,
                acknowledgedTurnKeys,
                activeTurnKey,
            ) { messages, chatId, requested, acknowledgedKeys, retainedKey ->
                val resultKey =
                    resolveActiveTurnSnapshotObserveKey(
                        requestedKey = requested?.takeIf { key -> key.chatId == chatId },
                        incompleteKey = incompleteAssistantTurnKey(chatId, messages),
                        acknowledgedKeys = acknowledgedKeys,
                        retainedKey = retainedKey,
                    )
                debugLog(
                    "ObserveKeyCompute",
                    "chatId=${chatId?.value} dbMsgs=${messages.size} " +
                        "req=${requested?.assistantMessageId?.value?.take(4)}@${requested?.chatId?.value} " +
                        "ack=${acknowledgedKeys.map { it.assistantMessageId.value.take(4) }} " +
                        "retained=${retainedKey?.assistantMessageId?.value?.take(4)} " +
                        "result=${resultKey?.assistantMessageId?.value?.take(4)}",
                )
                resultKey
            }.distinctUntilChanged()
                .shareIn(
                    scope = scope,
                    started = SharingStarted.Eagerly,
                    replay = 1,
                )

        private fun providerAssignedFlow(modelType: ModelType): Flow<Boolean> =
            settingsUseCases.assignments
                .getDefaultModels()
                .map { assignments ->
                    assignments.any { assignment ->
                        assignment.modelType == modelType &&
                            when (modelType) {
                                ModelType.TTS -> assignment.ttsProviderId != null
                                ModelType.LIVE_VOICE -> assignment.liveVoiceProviderId != null
                                else -> false
                            }
                    }
                }.distinctUntilChanged()

        private fun observeSnapshotStates(
            scope: CoroutineScope,
            snapshotObserveKey: Flow<ActiveChatTurnKey?>,
            debugLog: (tag: String, message: String) -> Unit,
        ): StateFlow<ActiveTurnSnapshotState> {
            val state =
                MutableStateFlow(
                    ActiveTurnSnapshotState(key = null, snapshot = null),
                )
            scope.launch {
                snapshotObserveKey.collectLatest { key ->
                    if (key == null) {
                        debugLog("ChatVM", "snapshotFlow key=null snapshot=null")
                        state.value = ActiveTurnSnapshotState(key = null, snapshot = null)
                    } else {
                        state.value = ActiveTurnSnapshotState(key = key, snapshot = null)
                        observeActiveChatTurnSnapshot(key)
                            .conflate()
                            .distinctUntilChanged()
                            .collect { snapshot ->
                                debugLog(
                                    "ChatVM",
                                    "snapshotFlow key=${key.assistantMessageId.value} " +
                                        "snapshot=${snapshot?.messages?.values?.firstOrNull()?.messageState} " +
                                        "segs=${snapshot?.messages?.values?.firstOrNull()?.transcriptSegments?.size}",
                                )
                                state.value = ActiveTurnSnapshotState(key = key, snapshot = snapshot)
                            }
                    }
                }
            }
            return state.asStateFlow()
        }

        private companion object {
            private const val SUBSCRIBE_TIMEOUT_MS = 5000L
        }
    }

data class DbMessagesFingerprint(
    val messages: List<DbMessageFingerprint>,
)

data class DbMessageFingerprint(
    val id: MessageId,
    val updatedAt: Long?,
    val messageState: MessageState,
    val toolCallStatuses: List<ToolCallStatus>,
    val fallbackMessage: Message?,
)

/** Structural fingerprint used to suppress redundant db-message emissions. */
fun List<Message>.dbMessagesFingerprint(): DbMessagesFingerprint =
    DbMessagesFingerprint(
        messages =
            map { message ->
                DbMessageFingerprint(
                    id = message.id,
                    updatedAt = message.updatedAt,
                    messageState = message.messageState,
                    toolCallStatuses =
                        message.transcriptSegments
                            .filterIsInstance<MessageTranscriptSegment.ToolCalls>()
                            .flatMap { segment -> segment.calls.map { call -> call.status } },
                    fallbackMessage = message.takeIf { it.updatedAt == null },
                )
            },
    )
