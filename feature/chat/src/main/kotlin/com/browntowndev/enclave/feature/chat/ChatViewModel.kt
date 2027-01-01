package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.chat.ActiveTurnSnapshotState
import com.browntowndev.enclave.application.usecase.chat.ChatSessionInteractor
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.application.usecase.chat.ClearActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.application.usecase.chat.GetSelectedChatModeUseCase
import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.application.usecase.chat.MarkWebSearchSourcesExtractedUseCase
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.chat.SetSelectedChatModeUseCase
import com.browntowndev.enclave.application.usecase.chat.dbMessagesFingerprint
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.ObserveOutboundToolConfirmationUseCase
import com.browntowndev.enclave.application.usecase.inference.ResolveOutboundToolConfirmationUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveChatStudioMediaUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.delegates.CacChooserActions
import com.browntowndev.enclave.feature.chat.delegates.CacRepoPickerActions
import com.browntowndev.enclave.feature.chat.delegates.CacSessionActions
import com.browntowndev.enclave.feature.chat.delegates.ChatGenerationActions
import com.browntowndev.enclave.feature.chat.delegates.ChatGenerationCallbacks
import com.browntowndev.enclave.feature.chat.delegates.ChatInputActions
import com.browntowndev.enclave.feature.chat.delegates.ChatNoticeActions
import com.browntowndev.enclave.feature.chat.delegates.ChatNoticeCallbacks
import com.browntowndev.enclave.feature.chat.delegates.ChatStatsActions
import com.browntowndev.enclave.feature.chat.delegates.ChatModelAssignment
import com.browntowndev.enclave.feature.chat.delegates.ChatOptionalPackActions
import com.browntowndev.enclave.feature.chat.delegates.ChatShareActions
import com.browntowndev.enclave.feature.chat.delegates.ChatSteerEditor
import com.browntowndev.enclave.feature.chat.delegates.ChatVoiceActions
import com.browntowndev.enclave.feature.chat.delegates.ProviderAuthActions
import com.browntowndev.enclave.feature.chat.delegates.CacSessionCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatInputCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatShareCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatTelemetryCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatUiStateReducer
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import com.browntowndev.enclave.feature.chat.delegates.LiveVoiceCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ProviderAuthCoordinator
import com.browntowndev.enclave.feature.chat.delegates.SpeechInputCoordinator
import com.browntowndev.enclave.feature.chat.delegates.SpeechNoticeState
import com.browntowndev.enclave.feature.chat.delegates.TtsController
import com.browntowndev.enclave.feature.chat.mapping.ChatMessageUiMapper
import com.browntowndev.enclave.feature.chat.mapping.PhotoAttachmentPolicy
import com.browntowndev.enclave.feature.chat.mapping.PhotoAttachmentPolicyResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingCommand
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel for the Chat screen.
 * Wires domain ports and feature delegates into a single [ChatUiState] flow.
 */

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class ChatViewModel
    @Inject
    constructor(
        private val coreDeps: ChatCoreDeps,
        private val inputDeps: ChatInputDeps,
        private val sessionDeps: ChatSessionDeps,
        private val uiDeps: ChatUiDeps,
        private val toolDeps: ChatToolDeps,
        private val savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        private val chatUseCases: ChatUseCases
            get() = coreDeps.chatUseCases

        private val chatSessionInteractor: ChatSessionInteractor
            get() = coreDeps.chatSessionInteractor

        internal val clearActiveChatTurnSnapshot: ClearActiveChatTurnSnapshotUseCase
            get() = coreDeps.clearActiveChatTurnSnapshot


        internal val getSelectedChatMode: GetSelectedChatModeUseCase
            get() = coreDeps.getSelectedChatMode

        internal val setSelectedChatMode: SetSelectedChatModeUseCase
            get() = coreDeps.setSelectedChatMode

        internal val inferenceOrchestrator: InferenceOrchestrator
            get() = inputDeps.inferenceOrchestrator

        internal val chatInputCoordinator: ChatInputCoordinator
            get() = inputDeps.chatInputCoordinator

        internal val speechInputCoordinator: SpeechInputCoordinator
            get() = inputDeps.speechInputCoordinator

        internal val ttsController: TtsController
            get() = inputDeps.ttsController


        internal val cacSessionCoordinator: CacSessionCoordinator
            get() = sessionDeps.cacSessionCoordinator

        internal val providerAuthCoordinator: ProviderAuthCoordinator
            get() = sessionDeps.providerAuthCoordinator

        internal val chatShareCoordinator: ChatShareCoordinator
            get() = sessionDeps.chatShareCoordinator

        internal val chatTelemetryCoordinator: ChatTelemetryCoordinator
            get() = sessionDeps.chatTelemetryCoordinator

        private val chatUiStateReducer: ChatUiStateReducer
            get() = uiDeps.chatUiStateReducer

        internal val chatMessageUiMapper: ChatMessageUiMapper
            get() = uiDeps.chatMessageUiMapper

        internal val photoAttachmentPolicyResolver: PhotoAttachmentPolicyResolver
            get() = uiDeps.photoAttachmentPolicyResolver

        internal val liveVoiceCoordinator: LiveVoiceCoordinator
            get() = uiDeps.liveVoiceCoordinator

        internal val errorHandler: ViewModelErrorHandler
            get() = toolDeps.errorHandler


        private val observeChatStudioMedia: ObserveChatStudioMediaUseCase
            get() = inputDeps.observeChatStudioMedia

        internal val inferenceLockManager: InferenceLockManager
            get() = toolDeps.inferenceLockManager

        private val observeOutboundToolConfirmation: ObserveOutboundToolConfirmationUseCase
            get() = toolDeps.observeOutboundToolConfirmation

        internal val resolveOutboundToolConfirmation: ResolveOutboundToolConfirmationUseCase
            get() = toolDeps.resolveOutboundToolConfirmation

        internal val optionalPackCoordinator: InFeatureOptionalPackCoordinator
            get() = toolDeps.optionalPackCoordinator

        internal val setDefaultModel: SetDefaultModelUseCase
            get() = toolDeps.setDefaultModel

        internal val vmScope: CoroutineScope
            get() = viewModelScope

        val initialChatId: ChatId?
            get() = savedStateHandle.get<String>(ChatNavArgs.CHAT_ID)?.let { ChatId(it) }

        val shareUiEvents = chatShareCoordinator.shareUiEvents
        internal val chatErrorMessagesChannel = Channel<Int>(Channel.BUFFERED)
        val chatErrorMessages: Flow<Int> = chatErrorMessagesChannel.receiveAsFlow()

        private val pendingOutboundToolConfirmationFlow: StateFlow<OutboundToolConfirmationUi?> =
            observeOutboundToolConfirmation()
                .map { request ->
                    request?.let {
                        OutboundToolConfirmationUi(
                            requestId = it.requestId,
                            toolName = it.toolName,
                        )
                    }
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                    initialValue = null,
                )

        private val navigationChatIdFlow =
            savedStateHandle
                .getStateFlow<String?>(ChatNavArgs.CHAT_ID, null)
                .map { chatIdValue -> chatIdValue?.let { ChatId(it) } }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                    initialValue = initialChatId,
                )

        // ENC-525: session read-model flows owned by the application-layer interactor.
        internal val chatSessionFlows =
            chatSessionInteractor.sessionFlows(
                scope = viewModelScope,
                navigationChatId = navigationChatIdFlow,
                sessionChatId = inferenceOrchestrator.currentChatId,
                optimisticUserMessage = inferenceOrchestrator.optimisticUserMessage,
                debugLog = { tag, message -> DebugLog.d(tag, message) },
            )

        internal val activeChatIdFlow = chatSessionFlows.activeChatId

        private val activeChatIdStringStateFlow =
            activeChatIdFlow.map { it?.value }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                initialValue = initialChatId?.value,
            )

        private val settingsStateFlow =
            chatSessionFlows.settings.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                initialValue =
                    SettingsData(),
            )
        internal val dbMessagesFlow = chatSessionFlows.dbMessages
        internal val mergedDbMessagesFlow = chatSessionFlows.mergedDbMessages
        internal val activeTurnKeyFlow = chatSessionFlows.activeTurnKey
        internal val activeTurnSnapshotStateFlow = chatSessionFlows.snapshotStates
        internal val modelDisplayNamesFlow = chatSessionFlows.modelDisplayNames
        internal val hasConfiguredChatModelFlow = chatSessionFlows.hasConfiguredChatModel
        internal val hasTtsProviderAssignedFlow = chatSessionFlows.hasTtsProviderAssigned
        internal val hasLiveVoiceProviderAssignedFlow = chatSessionFlows.hasLiveVoiceProviderAssigned

        // ENC-1395: action collaborators owned by this ViewModel. Each holds
        // its cohesive event group with the state and dependencies it needs;
        // call sites go through the collaborator instead of extension parts.
        internal val chatModelAssignment = ChatModelAssignment(coreDeps, inputDeps, uiDeps, toolDeps, vmScope, chatErrorMessagesChannel)
        internal val chatInputActions = ChatInputActions(coreDeps, inputDeps, uiDeps, toolDeps, vmScope)
        internal val chatVoiceActions = ChatVoiceActions(inputDeps, uiDeps, vmScope) { uiState.value }
        internal val chatGenerationActions: ChatGenerationActions = ChatGenerationActions(
            coreDeps, inputDeps, uiDeps, toolDeps, vmScope,
            ChatGenerationCallbacks(
                initialChatIdProvider = { initialChatId },
                uiState = { uiState.value },
                onStopTts = { chatVoiceActions.onStopTts() },
                dismissModelOverrideSheet = { chatModelAssignment.mutableSheetVisibleState.value = false },
                sessionFlows = chatSessionFlows,
                clearNotices = { chatNoticeActions.clearNotices() },
            ),
        )
        internal val chatNoticeActions: ChatNoticeActions = ChatNoticeActions(
            inputDeps,
            ChatNoticeCallbacks(
                uiState = { uiState.value },
                onSendMessage = { chatGenerationActions.onSendMessage() },
            ),
        )
        internal val noticeQueue: List<ChatNotice> get() = chatNoticeActions.noticeQueue
        internal val chatStatsActions = ChatStatsActions(sessionDeps, inputDeps, vmScope, chatSessionFlows) { initialChatId }
        internal val chatShareActions = ChatShareActions(sessionDeps, inputDeps, vmScope) { initialChatId }
        internal val chatOptionalPackActions = ChatOptionalPackActions(toolDeps, vmScope)
        internal val cacChooserActions = CacChooserActions(sessionDeps, vmScope)
        internal val cacRepoPickerActions = CacRepoPickerActions(sessionDeps, vmScope)
        internal val cacSessionActions = CacSessionActions(sessionDeps, vmScope)
        internal val providerAuthActions = ProviderAuthActions(sessionDeps, vmScope)
        internal val chatSteerEditor = ChatSteerEditor(inputDeps, toolDeps, vmScope) { uiState.value.queuedSteers }

        private val photoAttachmentPolicyFlow =
            combine(
                chatSessionFlows.settings,
                chatInputCoordinator.selectedMode,
                chatInputCoordinator.selectedModelOverride,
            ) { _, selectedMode, modelOverride ->
                selectedMode to modelOverride
            }.mapLatest { (selectedMode, modelOverride) ->
                photoAttachmentPolicyResolver.resolve(selectedMode, modelOverride)
            }

        private val uiInputsFlow = buildUiInputsFlow()

        internal val uiInputsWithPolicyFlow =
            combine(
                uiInputsFlow,
                photoAttachmentPolicyFlow,
            ) { inputs, attachmentPolicy ->
                UiInputsWithPolicy(inputs, attachmentPolicy)
            }

        internal val ttsPlaybackFlow = buildTtsPlaybackFlow()

        private val studioMediaFlow =
            observeChatStudioMedia()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS), emptyMap())

        private val chatUiCombineInputsFlow = buildChatUiCombineInputsFlow()

        internal val reduceResultFlow =
            chatUiCombineInputsFlow
                .scan(ReduceAccumulator()) { accumulator, inputs ->
                    val reduceResult =
                        chatUiStateReducer.reduce(
                            buildReduceParams(
                                inputs = inputs,
                                hapticState = accumulator.hapticState,
                                mediaReconcileMemo = accumulator.mediaReconcileMemo,
                            ),
                        )
                    // Enrol freshly detected failure notices for the inline error surface.
                    if (reduceResult.newNotices.isNotEmpty()) {
                        chatNoticeActions.enqueueNotices(reduceResult.newNotices)
                    }
                    ReduceAccumulator(
                        hapticState = reduceResult.hapticState,
                        mediaReconcileMemo = reduceResult.mediaReconcileMemo,
                        reduceResult = reduceResult,
                    )
                }.mapNotNull { accumulator -> accumulator.reduceResult }
                .flowOn(coreDeps.reducerDispatcher)
                .shareIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                    replay = 1,
                )

        private val uiStateWithoutPendingConfirmation: Flow<ChatUiState> =
            buildUiStateWithoutPendingConfirmation()

        private val uiStateWithPendingConfirmation: Flow<ChatUiState> =
            combine(uiStateWithoutPendingConfirmation, pendingOutboundToolConfirmationFlow) { state, pendingConfirmation ->
                state.copy(pendingOutboundToolConfirmation = pendingConfirmation)
            }

        val uiState: StateFlow<ChatUiState> =
            combine(
                uiStateWithPendingConfirmation,
                cacSessionCoordinator.uiState,
                providerAuthCoordinator.cardState,
                optionalPackCoordinator.prompt,
            ) { state, cacSession, providerAuthCard, packPrompt ->
                state.copy(
                    cacSession = cacSession.copy(providerAuthCard = providerAuthCard),
                    optionalPackPrompt = packPrompt,
                )
            }.combine(chatNoticeActions.noticeQueueFlow) { state, notices ->
                state.copy(pendingNotices = notices)
            }.stateIn(
                scope = viewModelScope,
                started = ResettingWhileSubscribedSharingStarted(SUBSCRIBE_TIMEOUT_MS),
                initialValue = ChatUiState(),
            )

        internal fun mapToChatMessageForTesting(message: Message): ChatMessage =
            chatMessageUiMapper.map(message, modelDisplayNamesFlow.value)

        internal fun activeChatIdStringFlow(): StateFlow<String?> = activeChatIdStringStateFlow

        internal fun settingsDataFlow(): StateFlow<SettingsData> = settingsStateFlow

        internal fun studioMediaStateFlow():
            StateFlow<Map<String, StudioMediaAsset>> =
            studioMediaFlow

        init {
            startChatCoordinators()
            observeChatFailures()
            observeTurnAndToolEvents()
        }

        // Public seam for the :app shared-chat nav destination (ENC-1395);
        // collaborators stay internal to this module.
        fun onLoadSharedChat(shareId: String) = chatShareActions.onLoadSharedChat(shareId)

        // Public seam for the :app chat destination switcher result (ENC-1428).
        fun onPrSheetOpenRequested() = cacSessionActions.onCacPrSheetOpenRequested()

        override fun onCleared() {
            super.onCleared()
            inferenceOrchestrator.detachOnViewModelCleared()
            liveVoiceCoordinator.cancel()
            speechInputCoordinator.stopListening()
            chatVoiceActions.onStopTts()
        }

        companion object {
            internal const val TAG = "ChatViewModel"
            private const val SUBSCRIBE_TIMEOUT_MS = 5000L
        }
    }

/**
 * WhileSubscribed variant that resets the replay cache on stop.
 * After the stop timeout, the StateFlow returns to its initial value.
 * A stale configured claim must not survive a long unsubscribe.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
private class ResettingWhileSubscribedSharingStarted(
    private val stopTimeoutMillis: Long,
) : SharingStarted {
    override fun command(subscriptionCount: StateFlow<Int>): Flow<SharingCommand> =
        subscriptionCount.mapLatest { count ->
            if (count > 0) {
                SharingCommand.START
            } else {
                delay(stopTimeoutMillis)
                SharingCommand.STOP_AND_RESET_REPLAY_CACHE
            }
        }
}

private data class ReduceAccumulator(
    val hapticState: ChatUiStateReducer.HapticReducerState = ChatUiStateReducer.HapticReducerState(),
    val mediaReconcileMemo: ChatUiStateReducer.MediaReconcileMemo = ChatUiStateReducer.MediaReconcileMemo(),
    val reduceResult: ChatUiStateReducer.ReduceResult? = null,
)

internal data class ChatUiCombineInputs(
    val inputsWithPolicy: UiInputsWithPolicy,
    val isBlocked: Boolean,
    val dbMessages: List<Message>,
    val activeTurnSnapshotState: ActiveTurnSnapshotState,
    val ttsPlayback: TtsPlaybackState,
    val studioMediaMap: Map<String, StudioMediaAsset>,
    val shareState: ShareState,
    val isReadOnly: Boolean,
    val sharedMessages: List<Message>,
    val modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
    val chatId: ChatId?,
    val hasLiveVoiceProviderAssigned: Boolean,
    val liveVoiceState: LiveVoiceUiState,
    val hasConfiguredChatModel: Boolean,
)

private fun buildReduceParams(
    inputs: ChatUiCombineInputs,
    hapticState: ChatUiStateReducer.HapticReducerState,
    mediaReconcileMemo: ChatUiStateReducer.MediaReconcileMemo,
): ChatUiStateReducer.ReduceParams {
    val uiInputs = inputs.inputsWithPolicy.inputs
    return ChatUiStateReducer.ReduceParams(
        settings = uiInputs.settings,
        inputText = uiInputs.inputText,
        selectedMode = uiInputs.selectedMode,
        selectedModelOverride = uiInputs.selectedModelOverride,
        selectedImageUris = uiInputs.selectedImageUris,
        selectedFileName = uiInputs.selectedFileName,
        speechState = uiInputs.speechState,
        attachmentPolicy = inputs.inputsWithPolicy.attachmentPolicy,
        isGlobalInferenceBlocked = inputs.isBlocked,
        dbMessages = inputs.dbMessages,
        activeTurnKey = inputs.activeTurnSnapshotState.key,
        activeTurnSnapshot = inputs.activeTurnSnapshotState.snapshot,
        hasTtsProviderAssigned = inputs.ttsPlayback.hasTtsProviderAssigned,
        isPlayingTts = inputs.ttsPlayback.isPlayingTts,
        isLoadingTts = inputs.ttsPlayback.isLoadingTts,
        isPausedTts = inputs.ttsPlayback.isPausedTts,
        studioMediaMap = inputs.studioMediaMap,
        shareState = inputs.shareState,
        isReadOnly = inputs.isReadOnly,
        sharedMessages = inputs.sharedMessages,
        chatId = inputs.chatId,
        modelDisplayNames = inputs.modelDisplayNames,
        hasConfiguredChatModel = inputs.hasConfiguredChatModel,
        liveVoiceState = inputs.liveVoiceState,
        dictationNotices = uiInputs.dictationNotices,
        hasLiveVoiceProviderAssigned = inputs.hasLiveVoiceProviderAssigned,
        hapticState = hapticState,
        mediaReconcileMemo = mediaReconcileMemo,
    )
}

internal data class UiInputs(
    val settings: SettingsData,
    val inputText: String,
    val selectedMode: ChatModeUi,
    val selectedModelOverride: ChatModelOverride?,
    val selectedImageUris: List<String>,
    val selectedFileName: String?,
    val speechState: SpeechState,
    val dictationNotices: SpeechNoticeState = SpeechNoticeState(),
)

internal data class ModelOverrideSheetAssets(
    val localAssets: List<LocalModelAssetUi> = emptyList(),
    val apiAssets: List<ApiModelAssetUi> = emptyList(),
    val providedAssets: List<ProvidedModelAssetUi> = emptyList(),
)

internal data class UiInputsWithPolicy(
    val inputs: UiInputs,
    val attachmentPolicy: PhotoAttachmentPolicy,
)

internal data class TtsPlaybackState(
    val hasTtsProviderAssigned: Boolean,
    val isPlayingTts: Boolean,
    val isLoadingTts: Boolean,
    val isPausedTts: Boolean,
)

internal fun List<Message>.dbMessagesFingerprintForTesting(): Any = dbMessagesFingerprint()
