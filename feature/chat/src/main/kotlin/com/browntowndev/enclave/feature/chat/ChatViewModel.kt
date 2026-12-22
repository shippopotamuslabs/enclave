package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import com.browntowndev.enclave.domain.model.download.FeaturePackScope

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.chat.ActiveTurnSnapshotState
import com.browntowndev.enclave.application.usecase.chat.ChatSessionInteractor
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.application.usecase.chat.ClearActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.application.usecase.chat.GetSelectedChatModeUseCase
import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.application.usecase.chat.MarkWebSearchSourcesExtractedUseCase
import com.browntowndev.enclave.application.usecase.chat.SetSelectedChatModeUseCase
import com.browntowndev.enclave.application.usecase.chat.dbMessagesFingerprint
import com.browntowndev.enclave.application.usecase.chat.maybeAcknowledgeCompletedTurn
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.ObserveOutboundToolConfirmationUseCase
import com.browntowndev.enclave.application.usecase.inference.ResolveOutboundToolConfirmationUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveChatStudioMediaUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.FileAttachment
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.BuildConfig
import com.browntowndev.enclave.feature.chat.delegates.ArtifactExportCoordinator
import com.browntowndev.enclave.feature.chat.delegates.CacSessionCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatInputCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatShareCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatTelemetryCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ChatUiStateReducer
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import com.browntowndev.enclave.feature.chat.delegates.LiveVoiceCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ProviderAuthCoordinator
import com.browntowndev.enclave.feature.chat.delegates.SpeechInputCoordinator
import com.browntowndev.enclave.feature.chat.delegates.ToolExecutionBannerCoordinator
import com.browntowndev.enclave.feature.chat.delegates.TtsController
import com.browntowndev.enclave.feature.chat.mapping.ChatMessageUiMapper
import com.browntowndev.enclave.feature.chat.mapping.PhotoAttachmentPolicyResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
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
// ENC-943 (TooManyFunctions, 79 functions): ChatViewModel is the pre-existing ENC-897 allowlisted screen facade over chat delegates; grouping rejected: splitting would scatter the chat screen lifecycle across delegates.
// ENC-943 (LongParameterList, 30 params): ChatViewModel is the pre-existing ENC-897 allowlisted screen facade over chat delegates; grouping rejected: splitting would scatter the chat screen lifecycle across delegates.
// ENC-943 (LargeClass, 738 lines): ChatViewModel is the pre-existing ENC-897 allowlisted screen facade over chat delegates; grouping rejected: splitting would scatter the chat screen lifecycle across delegates.
@Suppress("TooManyFunctions", "LongParameterList", "LargeClass")
class ChatViewModel
    @Inject
    constructor(
        private val chatUseCases: ChatUseCases,
        private val chatSessionInteractor: ChatSessionInteractor,
        private val savedStateHandle: SavedStateHandle,
        inferenceLockManager: InferenceLockManager,
        private val clearActiveChatTurnSnapshot: ClearActiveChatTurnSnapshotUseCase,
        private val markWebSearchSourcesExtracted: MarkWebSearchSourcesExtractedUseCase,
        private val errorHandler: ViewModelErrorHandler,
        private val loggingPort: LoggingPort,
        private val observeChatStudioMedia: ObserveChatStudioMediaUseCase,
        private val inferenceOrchestrator: InferenceOrchestrator,
        private val chatInputCoordinator: ChatInputCoordinator,
        private val speechInputCoordinator: SpeechInputCoordinator,
        private val ttsController: TtsController,
        private val toolExecutionBannerCoordinator: ToolExecutionBannerCoordinator,
        private val cacSessionCoordinator: CacSessionCoordinator,
        private val providerAuthCoordinator: ProviderAuthCoordinator,
        private val artifactExportCoordinator: ArtifactExportCoordinator,
        private val chatShareCoordinator: ChatShareCoordinator,
        private val chatTelemetryCoordinator: ChatTelemetryCoordinator,
        private val chatUiStateReducer: ChatUiStateReducer,
        private val chatMessageUiMapper: ChatMessageUiMapper,
        private val photoAttachmentPolicyResolver: PhotoAttachmentPolicyResolver,
        private val liveVoiceCoordinator: LiveVoiceCoordinator,
        private val getSelectedChatMode: GetSelectedChatModeUseCase,
        private val setSelectedChatMode: SetSelectedChatModeUseCase,
        private val localModelAssetUiMapper: LocalModelAssetUiMapper,
        private val apiModelAssetUiMapper: ApiModelAssetUiMapper,
        private val observeOutboundToolConfirmation: ObserveOutboundToolConfirmationUseCase,
        private val resolveOutboundToolConfirmation: ResolveOutboundToolConfirmationUseCase,
        private val optionalPackCoordinator: InFeatureOptionalPackCoordinator,
    ) : ViewModel() {
        val initialChatId: ChatId?
            get() = savedStateHandle.get<String>(ChatNavArgs.CHAT_ID)?.let { ChatId(it) }

        val artifactExportMessages = artifactExportCoordinator.artifactExportMessages
        val shareUiEvents = chatShareCoordinator.shareUiEvents
        private val _chatErrorMessages = Channel<Int>(Channel.BUFFERED)
        val chatErrorMessages: Flow<Int> = _chatErrorMessages.receiveAsFlow()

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

        private val _isModelOverrideSheetVisible = MutableStateFlow(false)

        private val modelOverrideSheetAssetsFlow =
            chatUseCases
                .getChatCapablePresetsUseCase()
                .map { presets ->
                    ModelOverrideSheetAssets(
                        localAssets = presets.localAssets.map(localModelAssetUiMapper::map),
                        apiAssets = presets.apiAssets.map(apiModelAssetUiMapper::map),
                    )
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                    initialValue = ModelOverrideSheetAssets(),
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
        private val chatSessionFlows =
            chatSessionInteractor.sessionFlows(
                scope = viewModelScope,
                navigationChatId = navigationChatIdFlow,
                sessionChatId = inferenceOrchestrator.currentChatId,
                optimisticUserMessage = inferenceOrchestrator.optimisticUserMessage,
                requestedTurnKey = inferenceOrchestrator.requestedTurnKey,
                acknowledgedTurnKeys = inferenceOrchestrator.acknowledgedTurnKeys,
                debugLog = { tag, message ->
                    if (BuildConfig.DEBUG) {
                        loggingPort.debug(tag, message)
                    }
                },
            )

        private val activeChatIdFlow = chatSessionFlows.activeChatId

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
                    com.browntowndev.enclave.application.port.repository
                        .SettingsData(),
            )
        private val dbMessagesFlow = chatSessionFlows.dbMessages
        private val mergedDbMessagesFlow = chatSessionFlows.mergedDbMessages
        private val activeTurnKeyFlow = chatSessionFlows.activeTurnKey
        private val activeTurnSnapshotStateFlow = chatSessionFlows.snapshotStates
        private val modelDisplayNamesFlow = chatSessionFlows.modelDisplayNames
        private val hasConfiguredChatModelFlow = chatSessionFlows.hasConfiguredChatModel
        private val hasTtsProviderAssignedFlow = chatSessionFlows.hasTtsProviderAssigned
        private val hasLiveVoiceProviderAssignedFlow = chatSessionFlows.hasLiveVoiceProviderAssigned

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

        private val uiInputsFlow =
            combine(
                chatSessionFlows.settings,
                chatInputCoordinator.inputText,
                chatInputCoordinator.selectedMode,
                chatInputCoordinator.selectedModelOverride,
                chatInputCoordinator.selectedImageUris,
                chatInputCoordinator.selectedFileName,
                speechInputCoordinator.speechState,
                speechInputCoordinator.canUndoCleanup,
            ) { args: Array<Any?> ->
                UiInputs(
                    settings = args[0] as SettingsData,
                    inputText = args[1] as String,
                    selectedMode = args[2] as ChatModeUi,
                    selectedModelOverride = args[3] as ChatModelOverride?,
                    selectedImageUris = args[4] as List<String>,
                    selectedFileName = args[5] as String?,
                    speechState = args[6] as SpeechState,
                    canUndoDictationCleanup = args[7] as Boolean,
                )
            }

        private val uiInputsWithPolicyFlow =
            combine(
                uiInputsFlow,
                photoAttachmentPolicyFlow,
            ) { inputs, attachmentPolicy ->
                UiInputsWithPolicy(inputs, attachmentPolicy)
            }

        private val ttsPlaybackFlow =
            combine(
                toolExecutionBannerCoordinator.activeToolCallBanner,
                hasTtsProviderAssignedFlow,
                ttsController.isPlayingTts,
                ttsController.isLoadingTts,
                ttsController.isPausedTts,
            ) { activeToolCallBanner, hasTtsProviderAssigned, isPlayingTts, isLoadingTts, isPausedTts ->
                TtsPlaybackState(
                    activeToolCallBanner = activeToolCallBanner,
                    hasTtsProviderAssigned = hasTtsProviderAssigned,
                    isPlayingTts = isPlayingTts,
                    isLoadingTts = isLoadingTts,
                    isPausedTts = isPausedTts,
                )
            }

        private val studioMediaFlow =
            observeChatStudioMedia()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS), emptyMap())

        private val chatUiCombineInputsFlow =
            combine(
                uiInputsWithPolicyFlow,
                inferenceLockManager.isInferenceBlocked,
                mergedDbMessagesFlow,
                activeTurnSnapshotStateFlow,
                ttsPlaybackFlow,
                studioMediaFlow,
                chatShareCoordinator.shareState,
                chatShareCoordinator.isReadOnly,
                chatShareCoordinator.sharedMessages,
                artifactExportCoordinator.artifactExportSheet,
                modelDisplayNamesFlow,
                activeChatIdFlow,
                hasLiveVoiceProviderAssignedFlow,
                liveVoiceCoordinator.state,
                hasConfiguredChatModelFlow,
            ) { args ->
                ChatUiCombineInputs(
                    inputsWithPolicy = args[0] as UiInputsWithPolicy,
                    isBlocked = args[1] as Boolean,
                    dbMessages = args[2] as List<Message>,
                    activeTurnSnapshotState = args[3] as ActiveTurnSnapshotState,
                    ttsPlayback = args[4] as TtsPlaybackState,
                    studioMediaMap = args[5] as Map<String, com.browntowndev.enclave.application.port.repository.StudioMediaAsset>,
                    shareState = args[6] as ShareState,
                    isReadOnly = args[7] as Boolean,
                    sharedMessages = args[8] as List<Message>,
                    artifactExportSheet = args[9] as ArtifactExportSheetState,
                    modelDisplayNames = args[10] as Map<ModelType, ModelDisplayNameResult>,
                    chatId = args[11] as ChatId?,
                    hasLiveVoiceProviderAssigned = args[12] as Boolean,
                    liveVoiceState = args[13] as LiveVoiceUiState,
                    hasConfiguredChatModel = args[14] as Boolean,
                )
            }

        private val reduceResultFlow =
            chatUiCombineInputsFlow
                .scan(ReduceAccumulator()) { accumulator, inputs ->
                    val reduceResult =
                        chatUiStateReducer.reduce(
                            buildReduceParams(
                                inputs = inputs,
                                hapticState = accumulator.hapticState,
                            ),
                        )
                    ReduceAccumulator(
                        hapticState = reduceResult.hapticState,
                        reduceResult = reduceResult,
                    )
                }.mapNotNull { accumulator -> accumulator.reduceResult }
                .shareIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                    replay = 1,
                )

        private val uiStateWithoutPendingConfirmation: Flow<ChatUiState> =
            combine(
                reduceResultFlow,
                chatTelemetryCoordinator.responseStatsSheet,
                chatTelemetryCoordinator.chatStatsSheet,
                _isModelOverrideSheetVisible,
                modelOverrideSheetAssetsFlow,
            ) { reduceResult, responseStatsSheet, chatStatsSheet, isSheetVisible, sheetAssets ->
                reduceResult.uiState.copy(
                    responseStatsSheet = responseStatsSheet,
                    chatStatsSheet = chatStatsSheet,
                    isModelOverrideSheetVisible = isSheetVisible,
                    modelOverrideSheetLocalAssets = sheetAssets.localAssets,
                    modelOverrideSheetApiAssets = sheetAssets.apiAssets,
                )
            }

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
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                initialValue = ChatUiState(),
            )

        fun onDownloadOptionalPack() = optionalPackCoordinator.onDownload(viewModelScope)

        fun onDeclineOptionalPack() = optionalPackCoordinator.onDecline(viewModelScope)

        fun onRepairOptionalPack() = optionalPackCoordinator.onRepair(viewModelScope)

        fun onUnassignBrokenOptionalPack() = optionalPackCoordinator.onUnassign(viewModelScope)

        init {
            optionalPackCoordinator.start(
                scope = viewModelScope,
                featureScope = FeaturePackScope.CHAT,
                operationNamePrefix = "chat",
            )
            cacSessionCoordinator.start(
                scope = viewModelScope,
                chatIdState = activeChatIdStringStateFlow,
                settingsFlow = settingsStateFlow,
            )
            providerAuthCoordinator.start(viewModelScope)

            viewModelScope.launch {
                val persistedMode = getSelectedChatMode().first()
                chatInputCoordinator.onModeChange(ChatModeMapper.run { persistedMode.toUi() })
            }

            activeChatIdFlow
                .onEach { chatId ->
                    chatShareCoordinator.onActiveChatChanged(chatId)
                }.launchIn(viewModelScope)

            inferenceOrchestrator.promptTooLargeFailures
                .onEach { failure ->
                    speechInputCoordinator.onInputChanged(failure.prompt)
                    chatInputCoordinator.onInputChange(failure.prompt)
                    _chatErrorMessages.send(R.string.chat_prompt_too_large)
                }.launchIn(viewModelScope)

            inferenceOrchestrator.messageNotSavedFailures
                .onEach {
                    _chatErrorMessages.send(R.string.chat_response_not_saved)
                }.launchIn(viewModelScope)

            combine(
                dbMessagesFlow,
                inferenceOrchestrator.optimisticUserMessage,
            ) { dbMessages, optimisticUserMessage ->
                optimisticUserMessage != null &&
                    dbMessages.any { message -> message.id == optimisticUserMessage.id }
            }.distinctUntilChanged()
                .onEach { optimisticConfirmedInDb ->
                    if (optimisticConfirmedInDb) {
                        inferenceOrchestrator.clearOptimisticUser()
                    }
                }.launchIn(viewModelScope)

            combine(
                reduceResultFlow,
                mergedDbMessagesFlow,
                activeTurnSnapshotStateFlow,
            ) { reduceResult, dbMessages, snapshotState ->
                Triple(reduceResult, dbMessages, snapshotState)
            }.onEach { (reduceResult, dbMessages, snapshotState) ->
                reduceResult.acknowledgedTurnKey?.let { key ->
                    maybeAcknowledgeCompletedTurn(
                        key = key,
                        dbMessages = dbMessages,
                        activeSnapshot = snapshotState.snapshot,
                        acknowledgedTurnKeys = inferenceOrchestrator.acknowledgedTurnKeys.value,
                        onAcknowledge = inferenceOrchestrator::acknowledgeTurn,
                    )
                }
            }.launchIn(viewModelScope)

            speechInputCoordinator.observeResults(viewModelScope) { text ->
                chatInputCoordinator.onInputChange(text)
            }

            toolExecutionBannerCoordinator.start(
                scope = viewModelScope,
                currentChatId = { inferenceOrchestrator.currentChatId.value },
                initialChatId = initialChatId,
                activeTurnKey = { activeTurnKeyFlow.value },
                onExtractingUrl = { url -> markWebSearchSourceExtracted(url) },
            )
        }

        fun onArtifactCardClick(
            messageId: MessageId,
            card: ArtifactCardUiModel,
        ) {
            artifactExportCoordinator.onArtifactCardClick(messageId, card)
        }

        fun dismissArtifactExportSheet() = artifactExportCoordinator.dismissArtifactExportSheet()

        fun onArtifactExportSelectFormat(format: WizardExportFormat) = artifactExportCoordinator.onArtifactExportSelectFormat(format)

        fun onArtifactExportSelectDestination(destination: WizardExportDestination) =
            artifactExportCoordinator.onArtifactExportSelectDestination(destination)

        fun onArtifactExportWizardBack() = artifactExportCoordinator.onArtifactExportWizardBack()

        fun onArtifactExportWizardNext() = artifactExportCoordinator.onArtifactExportWizardNext()

        fun onConfirmArtifactExport() {
            artifactExportCoordinator.onConfirmArtifactExport(
                scope = viewModelScope,
                currentChatId = inferenceOrchestrator.currentChatId.value,
                initialChatId = initialChatId,
            )
        }

        fun onInputChange(inputText: String) {
            speechInputCoordinator.onInputChanged(inputText)
            chatInputCoordinator.onInputChange(inputText)
        }

        /** ENC-1157: revert a dictation cleanup back to the raw transcript in one tap. */
        fun onUndoDictationCleanup() {
            speechInputCoordinator.undoCleanup()?.let { rawText ->
                chatInputCoordinator.onInputChange(rawText)
            }
        }

        fun onEditMessage(message: String) {
            speechInputCoordinator.onInputChanged(message)
            chatInputCoordinator.onInputChange(message)
        }

        fun onPlayTts(text: String) {
            ttsController.onPlayTts(
                text = text,
                scope = viewModelScope,
                hasTtsProviderAssigned = uiState.value.hasTtsProviderAssigned,
            )
        }

        fun onStopTts() = ttsController.onStopTts()

        fun onPauseTts() = ttsController.onPauseTts()

        fun onModeChange(mode: ChatModeUi) {
            chatInputCoordinator.onModeChange(mode)
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "chat.attachment.policy",
                    "Failed to evaluate attachment policy",
                    "Could not update the selected mode.",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val policy =
                    photoAttachmentPolicyResolver.resolve(
                        mode,
                        chatInputCoordinator.selectedModelOverride.value,
                    )
                if (!policy.isEnabled) {
                    chatInputCoordinator.clearSelectedImages()
                } else if (chatInputCoordinator.selectedImageUris.value.size > policy.maxItems) {
                    chatInputCoordinator.trimSelectedImages(policy.maxItems)
                }
            }
            if (mode != ChatModeUi.OTHER) {
                viewModelScope.launch {
                    setSelectedChatMode(ChatModeMapper.run { mode.toDomain() })
                }
            }
        }

        fun onOtherClick() {
            _isModelOverrideSheetVisible.value = true
        }

        fun onDismissModelOverrideSheet() {
            _isModelOverrideSheetVisible.value = false
        }

        fun onModelOverrideSelected(
            selection: com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
        ) {
            val sheetAssets = modelOverrideSheetAssetsFlow.value
            when (selection) {
                is com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Local -> {
                    val localId = selection.id
                    val displayName =
                        sheetAssets.localAssets
                            .flatMap { it.configurations }
                            .firstOrNull { it.id == localId }
                            ?.displayName
                            ?: sheetAssets.localAssets
                                .firstOrNull { asset -> asset.configurations.any { it.id == localId } }
                                ?.friendlyName
                            ?: "Local model"
                    chatInputCoordinator.onModelOverrideSelected(
                        ChatModelOverride.Local(
                            configId =
                                com.browntowndev.enclave.domain.model.config
                                    .LocalModelConfigurationId(localId),
                            displayName = displayName,
                        ),
                    )
                }
                is com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Api -> {
                    val apiId = selection.id
                    val displayName =
                        sheetAssets.apiAssets
                            .flatMap { it.configurations }
                            .firstOrNull { it.id == apiId }
                            ?.let { it.displayName.ifBlank { it.modelId } }
                            ?: sheetAssets.apiAssets
                                .firstOrNull { asset -> asset.configurations.any { it.id == apiId } }
                                ?.displayName
                            ?: "API model"
                    chatInputCoordinator.onModelOverrideSelected(
                        ChatModelOverride.Api(
                            configId =
                                com.browntowndev.enclave.domain.model.config
                                    .ApiModelConfigurationId(apiId),
                            displayName = displayName,
                        ),
                    )
                }
                else -> Unit
            }
            _isModelOverrideSheetVisible.value = false
        }

        fun onImagesSelected(uris: List<String>) {
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    ChatOperationNames.IMAGE_PREPARE,
                    "Failed to prepare images",
                    "Could not attach the selected images. Please try again.",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val policy =
                    photoAttachmentPolicyResolver.resolve(
                        chatInputCoordinator.selectedMode.value,
                        chatInputCoordinator.selectedModelOverride.value,
                    )
                if (!policy.isEnabled) {
                    chatInputCoordinator.clearSelectedImages()
                    return@launch
                }
                chatInputCoordinator.onImagesSelected(
                    uris = uris,
                    scope = viewModelScope,
                    maxItems = policy.maxItems,
                    append = true,
                )
            }
        }

        fun removeImage(uri: String) = chatInputCoordinator.removeImage(uri)

        fun clearSelectedImages() = chatInputCoordinator.clearSelectedImages()

        fun onFileSelected(uri: String?) = chatInputCoordinator.onFileSelected(uri, viewModelScope)

        fun clearSelectedFile() = chatInputCoordinator.clearSelectedFile()

        fun stopGeneration() {
            val currentUiState = uiState.value
            if (!currentUiState.isGenerating || !currentUiState.canStop) {
                loggingPort.debug(
                    TAG,
                    "stopGeneration ignored isGenerating=${currentUiState.isGenerating} canStop=${currentUiState.canStop}",
                )
                return
            }
            val activeTurnKey = activeTurnKeyFlow.value ?: currentUiState.activeTurnKeyFromIndicator()
            val finalContent =
                activeTurnKey
                    ?.let { key ->
                        activeTurnSnapshotStateFlow.value.snapshot
                            ?.messages
                            ?.get(key.assistantMessageId)
                    }?.content
            inferenceOrchestrator.stopInference(
                scope = viewModelScope,
                activeTurnKey = activeTurnKey,
                finalContent = finalContent,
            )
            toolExecutionBannerCoordinator.clearBanner()
        }

        fun onNavigationChatIdChanged(chatId: ChatId?) {
            inferenceOrchestrator.syncActiveChatFromNavigation(chatId)
        }

        fun createNewChat() {
            onStopTts()
            liveVoiceCoordinator.cancel()
            speechInputCoordinator.stopListening()
            activeTurnKeyFlow.value?.let { key ->
                viewModelScope.launch {
                    clearActiveChatTurnSnapshot(key)
                    inferenceOrchestrator.acknowledgeTurn(key)
                }
            }
            inferenceOrchestrator.createNewChat()
            chatInputCoordinator.clearInput()
            chatInputCoordinator.clearModelOverride()
            _isModelOverrideSheetVisible.value = false
            viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                val persistedMode = getSelectedChatMode().first()
                chatInputCoordinator.onModeChange(ChatModeMapper.run { persistedMode.toUi() })
            }
            toolExecutionBannerCoordinator.clearBanner()
        }

        fun onSendMessage() {
            val input = chatInputCoordinator.inputText.value
            val fileText = chatInputCoordinator.selectedFileText.value
            val fileName = chatInputCoordinator.selectedFileName.value

            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "chat.message.send",
                    "Failed to send message",
                    "Could not send message. Please try again.",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                if (!hasConfiguredChatModelFlow.first() && chatInputCoordinator.selectedModelOverride.value == null) {
                    return@launch
                }
                val selectedImageUris =
                    if (
                        photoAttachmentPolicyResolver
                            .resolve(
                                chatInputCoordinator.selectedMode.value,
                                chatInputCoordinator.selectedModelOverride.value,
                            ).isEnabled
                    ) {
                        chatInputCoordinator.selectedImageUris.value
                    } else {
                        emptyList()
                    }
                val fileAttachments =
                    if (fileText != null && fileName != null) {
                        listOf(FileAttachment(name = fileName, content = fileText))
                    } else {
                        emptyList()
                    }
                val responseMode =
                    ChatResponseModeMapper.fromSelection(
                        chatInputCoordinator.selectedMode.value,
                        chatInputCoordinator.selectedModelOverride.value,
                    )
                inferenceOrchestrator.sendMessage(
                    scope = viewModelScope,
                    input = input,
                    responseMode = responseMode,
                    selectedImageUris = selectedImageUris,
                    fileAttachments = fileAttachments,
                    initialChatId = initialChatId,
                    onInputCleared = {
                        speechInputCoordinator.clearUndoState()
                        chatInputCoordinator.clearInput()
                    },
                )
            }
        }

        fun onShareClick(messageId: MessageId) {
            chatShareCoordinator.onShareClick(
                messageId = messageId,
                chatId = inferenceOrchestrator.currentChatId.value ?: initialChatId,
            )
        }

        fun onShareTurn() {
            chatShareCoordinator.onShareTurn(
                scope = viewModelScope,
                chatId = inferenceOrchestrator.currentChatId.value ?: initialChatId,
            )
        }

        fun onShareFullChat() {
            chatShareCoordinator.onShareFullChat(
                scope = viewModelScope,
                chatId = inferenceOrchestrator.currentChatId.value ?: initialChatId,
            )
        }

        fun onDismissShareSheet() = chatShareCoordinator.onDismissShareSheet()

        fun onResponseStatsClick(messageId: MessageId) {
            val snapshot = activeTurnSnapshotStateFlow.value.snapshot
            // Only use in-memory telemetry rows that belong to the clicked message. Previously this fell
            // back to every message's rows in the active snapshot when the clicked message had none, which
            // inflated the displayed input total with unrelated rows and then "dropped" once persistence
            // replaced the in-memory data with the correct per-message rows.
            val inMemoryRows =
                snapshot
                    ?.messages
                    ?.get(messageId)
                    ?.telemetryRows
                    .orEmpty()
            chatTelemetryCoordinator.onResponseStatsClick(
                messageId = messageId,
                inMemoryTelemetryRows = inMemoryRows,
                scope = viewModelScope,
            )
        }

        fun onChatStatsClick() {
            val chatId = inferenceOrchestrator.currentChatId.value ?: initialChatId ?: return
            val snapshot = activeTurnSnapshotStateFlow.value.snapshot
            val inMemoryRows =
                snapshot
                    ?.messages
                    ?.values
                    ?.flatMap { it.telemetryRows }
                    .orEmpty()
            chatTelemetryCoordinator.onChatStatsClick(
                chatId = chatId,
                inMemoryTelemetryRows = inMemoryRows,
                scope = viewModelScope,
            )
        }

        fun dismissResponseStatsSheet() = chatTelemetryCoordinator.dismissResponseStats()

        fun dismissChatStatsSheet() = chatTelemetryCoordinator.dismissChatStats()

        fun onLoadSharedChat(
            shareId: String,
            decryptionKey: String? = null,
        ) {
            chatShareCoordinator.onLoadSharedChat(viewModelScope, shareId, decryptionKey)
        }

        fun onConfirmSharedChatImport() {
            chatShareCoordinator.onConfirmSharedChatImport(viewModelScope)
        }

        fun onCancelSharedChatImport() {
            chatShareCoordinator.onCancelSharedChatImport()
        }

        fun onMicClick() {
            speechInputCoordinator.onMicClick(viewModelScope, chatInputCoordinator.inputText.value)
        }

        fun onStartLiveVoice() {
            onStopTts()
            speechInputCoordinator.stopListening()
            liveVoiceCoordinator.start(
                scope = viewModelScope,
                chatId = uiState.value.chatId?.let { ChatId(it) },
            )
        }

        fun onEndLiveVoice() {
            liveVoiceCoordinator.end(viewModelScope)
        }

        fun onToggleMute() {
            liveVoiceCoordinator.toggleMute()
        }

        fun onApproveOutboundToolConfirmation(requestId: String) {
            resolveOutboundToolConfirmation(requestId = requestId, approved = true)
        }

        fun onDenyOutboundToolConfirmation(requestId: String) {
            resolveOutboundToolConfirmation(requestId = requestId, approved = false)
        }

        fun onCacRemoteSessionClick() = cacSessionCoordinator.openChooser(viewModelScope)

        fun onCacChooserEnvironmentSelected(environment: String) = cacSessionCoordinator.onEnvironmentSelected(environment)

        fun onCacChooserSearchQueryChange(query: String) = cacSessionCoordinator.onChooserSearchQueryChange(query)

        fun onCacFromGitHubClick() = cacSessionCoordinator.onFromGitHubClicked()

        fun onCacRepoPickerBack() = cacSessionCoordinator.onRepoPickerBack()

        fun onCacRepoPickerContinueClick() = cacSessionCoordinator.onRepoPickerContinue(viewModelScope)

        fun onCacChooserRepositorySelected(repository: String) = cacSessionCoordinator.onRepositorySelected(repository)

        fun onCacChooserRepoRetry() = cacSessionCoordinator.onRepoRetry(viewModelScope)

        fun onCacRepoConnectClick(openUrl: (String) -> Unit) =
            cacSessionCoordinator.onRepoConnectClick(viewModelScope, openUrl)

        fun onCacRepoBrowserOpenFailed(error: Exception) = cacSessionCoordinator.onBrowserOpenFailed(error)

        fun onProviderAuthConnectClick(openUrl: (String) -> Unit) =
            providerAuthCoordinator.onConnectClick(viewModelScope, openUrl)

        fun onProviderAuthBrowserOpenFailed(error: Exception) =
            providerAuthCoordinator.onBrowserOpenFailed(error)

        fun onProviderAuthResume() = providerAuthCoordinator.onResume(viewModelScope)

        fun onProviderAuthRetry() = providerAuthCoordinator.onRetry(viewModelScope)

        fun onProviderAuthContinue() = providerAuthCoordinator.onContinue()

        fun onProviderAuthCancel() = providerAuthCoordinator.onCancel()

        fun onProviderAuthDismiss() = providerAuthCoordinator.onDismiss()

        fun onCacChooserDismiss() = cacSessionCoordinator.dismissChooser()

        fun onCacChooserResume() = cacSessionCoordinator.refreshChooser(viewModelScope)

        fun onCacChooserRetryEnvironmentsLoad() =
            cacSessionCoordinator.refreshChooser(viewModelScope, reloadEnvironments = true)

        fun onCacStartSessionClick() = cacSessionCoordinator.requestStart()

        fun onCacStartConfirmed() = cacSessionCoordinator.confirmStart(viewModelScope)

        fun onCacStartDismissed() = cacSessionCoordinator.dismissPendingSheets()

        fun onCacPaywallDismissed() = cacSessionCoordinator.dismissPendingSheets()

        fun onCacWorkbenchClick(onNavigateToWorkbench: () -> Unit) {
            cacSessionCoordinator.onCacAccessClick(onNavigateToWorkbench)
        }

        fun onCacWorkingDiffClick(
            chatId: String?,
            onNavigateToWorkingDiff: (String) -> Unit,
        ) {
            cacSessionCoordinator.onCacAccessClick {
                chatId?.let(onNavigateToWorkingDiff)
            }
        }

        fun onCacSessionStopClick() = cacSessionCoordinator.stopSession(viewModelScope)

        fun onCacSessionBannerDismiss() = cacSessionCoordinator.dismissBanner()

        fun onCacEnvironmentApprovalHandled() = cacSessionCoordinator.clearPendingEnvironmentApproval()

        internal fun mapToChatMessageForTesting(message: Message): ChatMessage =
            chatMessageUiMapper.map(message, modelDisplayNamesFlow.value)

        private fun markWebSearchSourceExtracted(url: String) {
            val key = activeTurnKeyFlow.value ?: return
            viewModelScope.launch {
                markWebSearchSourcesExtracted(
                    key = key,
                    urls = listOf(url),
                )
            }
        }

        override fun onCleared() {
            super.onCleared()
            inferenceOrchestrator.detachOnViewModelCleared()
            liveVoiceCoordinator.cancel()
            speechInputCoordinator.stopListening()
            onStopTts()
        }

        companion object {
            private const val TAG = "ChatViewModel"
            private const val SUBSCRIBE_TIMEOUT_MS = 5000L
        }
    }

private data class ReduceAccumulator(
    val hapticState: ChatUiStateReducer.HapticReducerState = ChatUiStateReducer.HapticReducerState(),
    val reduceResult: ChatUiStateReducer.ReduceResult? = null,
)

private data class ChatUiCombineInputs(
    val inputsWithPolicy: UiInputsWithPolicy,
    val isBlocked: Boolean,
    val dbMessages: List<Message>,
    val activeTurnSnapshotState: ActiveTurnSnapshotState,
    val ttsPlayback: TtsPlaybackState,
    val studioMediaMap: Map<String, com.browntowndev.enclave.application.port.repository.StudioMediaAsset>,
    val shareState: ShareState,
    val isReadOnly: Boolean,
    val sharedMessages: List<Message>,
    val artifactExportSheet: ArtifactExportSheetState,
    val modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
    val chatId: ChatId?,
    val hasLiveVoiceProviderAssigned: Boolean,
    val liveVoiceState: LiveVoiceUiState,
    val hasConfiguredChatModel: Boolean,
)

private fun buildReduceParams(
    inputs: ChatUiCombineInputs,
    hapticState: ChatUiStateReducer.HapticReducerState,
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
        activeToolCallBanner = inputs.ttsPlayback.activeToolCallBanner,
        hasTtsProviderAssigned = inputs.ttsPlayback.hasTtsProviderAssigned,
        isPlayingTts = inputs.ttsPlayback.isPlayingTts,
        isLoadingTts = inputs.ttsPlayback.isLoadingTts,
        isPausedTts = inputs.ttsPlayback.isPausedTts,
        studioMediaMap = inputs.studioMediaMap,
        shareState = inputs.shareState,
        isReadOnly = inputs.isReadOnly,
        sharedMessages = inputs.sharedMessages,
        artifactExportSheet = inputs.artifactExportSheet,
        chatId = inputs.chatId,
        modelDisplayNames = inputs.modelDisplayNames,
        hasConfiguredChatModel = inputs.hasConfiguredChatModel,
        liveVoiceState = inputs.liveVoiceState,
        canUndoDictationCleanup = uiInputs.canUndoDictationCleanup,
        hasLiveVoiceProviderAssigned = inputs.hasLiveVoiceProviderAssigned,
        hapticState = hapticState,
    )
}

private data class UiInputs(
    val settings: SettingsData,
    val inputText: String,
    val selectedMode: ChatModeUi,
    val selectedModelOverride: ChatModelOverride?,
    val selectedImageUris: List<String>,
    val selectedFileName: String?,
    val speechState: SpeechState,
    val canUndoDictationCleanup: Boolean = false,
)

private data class ModelOverrideSheetAssets(
    val localAssets: List<com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi> = emptyList(),
    val apiAssets: List<com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi> = emptyList(),
)

private data class UiInputsWithPolicy(
    val inputs: UiInputs,
    val attachmentPolicy: com.browntowndev.enclave.feature.chat.mapping.PhotoAttachmentPolicy,
)

private data class TtsPlaybackState(
    val activeToolCallBanner: ToolCallBannerUi?,
    val hasTtsProviderAssigned: Boolean,
    val isPlayingTts: Boolean,
    val isLoadingTts: Boolean,
    val isPausedTts: Boolean,
)

private fun ChatUiState.activeTurnKeyFromIndicator(): ActiveChatTurnKey? {
    val chatId = chatId ?: return null
    val messageId = activeIndicatorMessageId ?: return null
    return messageId
        .takeIf { id ->
            messages.any { message -> message.id == id && message.role == MessageRole.Assistant }
        }?.let { id -> ActiveChatTurnKey(ChatId(chatId), MessageId(id)) }
}

internal fun List<Message>.dbMessagesFingerprintForTesting(): Any = dbMessagesFingerprint()
