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
import kotlinx.coroutines.CoroutineScope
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
 * Flow wiring and observer startup split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

internal fun ChatViewModel.buildUiInputsFlow(): Flow<UiInputs> {
    return combine(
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
}

internal fun ChatViewModel.buildChatUiCombineInputsFlow(): Flow<ChatUiCombineInputs> {
    return combine(
        uiInputsWithPolicyFlow,
        inferenceLockManager.isInferenceBlocked,
        mergedDbMessagesFlow,
        activeTurnSnapshotStateFlow,
        ttsPlaybackFlow,
        studioMediaStateFlow(),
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
}

internal fun ChatViewModel.buildTtsPlaybackFlow(): Flow<TtsPlaybackState> {
    return combine(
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
}

internal fun ChatViewModel.buildUiStateWithoutPendingConfirmation(): Flow<ChatUiState> {
    return combine(
        reduceResultFlow,
        chatTelemetryCoordinator.responseStatsSheet,
        chatTelemetryCoordinator.chatStatsSheet,
        mutableModelOverrideSheetVisibleFlow(),
        modelOverrideSheetAssetsStateFlow(),
    ) { reduceResult, responseStatsSheet, chatStatsSheet, isSheetVisible, sheetAssets ->
        reduceResult.uiState.copy(
            responseStatsSheet = responseStatsSheet,
            chatStatsSheet = chatStatsSheet,
            isModelOverrideSheetVisible = isSheetVisible,
            modelOverrideSheetLocalAssets = sheetAssets.localAssets,
            modelOverrideSheetApiAssets = sheetAssets.apiAssets,
        )
    }
}

internal fun ChatViewModel.startChatCoordinators() {
    optionalPackCoordinator.start(
        scope = vmScope,
        featureScope = FeaturePackScope.CHAT,
        operationNamePrefix = "chat",
    )
    cacSessionCoordinator.start(
        scope = vmScope,
        chatIdState = activeChatIdStringFlow(),
        settingsFlow = settingsDataFlow(),
    )
    providerAuthCoordinator.start(vmScope)

    vmScope.launch {
        val persistedMode = getSelectedChatMode().first()
        chatInputCoordinator.onModeChange(ChatModeMapper.run { persistedMode.toUi() })
    }

    activeChatIdFlow
        .onEach { chatId ->
            chatShareCoordinator.onActiveChatChanged(chatId)
        }.launchIn(vmScope)
}

internal fun ChatViewModel.observeChatFailures() {
    inferenceOrchestrator.promptTooLargeFailures
        .onEach { failure ->
            speechInputCoordinator.onInputChanged(failure.prompt)
            chatInputCoordinator.onInputChange(failure.prompt)
            _chatErrorMessages.send(R.string.chat_prompt_too_large)
        }.launchIn(vmScope)

    inferenceOrchestrator.messageNotSavedFailures
        .onEach {
            _chatErrorMessages.send(R.string.chat_response_not_saved)
        }.launchIn(vmScope)
}

internal fun ChatViewModel.observeTurnAndToolEvents() {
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
        }.launchIn(vmScope)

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
    }.launchIn(vmScope)

    speechInputCoordinator.observeResults(vmScope) { text ->
        chatInputCoordinator.onInputChange(text)
    }

    toolExecutionBannerCoordinator.start(
        scope = vmScope,
        currentChatId = { inferenceOrchestrator.currentChatId.value },
        initialChatId = initialChatId,
        activeTurnKey = { activeTurnKeyFlow.value },
        onExtractingUrl = { url -> markWebSearchSourceExtracted(url) },
    )
}

private fun ChatViewModel.markWebSearchSourceExtracted(url: String) {
    val key = activeTurnKeyFlow.value ?: return
    vmScope.launch {
        markWebSearchSourcesExtracted(
            key = key,
            urls = listOf(url),
        )
    }
}
