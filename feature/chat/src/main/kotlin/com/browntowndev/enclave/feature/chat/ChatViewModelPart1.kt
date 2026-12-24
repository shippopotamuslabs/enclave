package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.download.FeaturePackScope
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.chat.ActiveTurnSnapshotState
import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.application.usecase.chat.maybeAcknowledgeCompletedTurn
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.delegates.ChatUiStateReducer
import com.browntowndev.enclave.feature.chat.delegates.PendingChatSwapDefault
import com.browntowndev.enclave.feature.chat.delegates.PendingCouncilSeatDefault
import com.browntowndev.enclave.feature.chat.stats.ChatStatsSheetUiState
import com.browntowndev.enclave.feature.chat.stats.ResponseStatsSheetUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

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
    // Typed nested combines (ENC-623 R1): the 7-input vararg combine forced
    // Array casts. Two sub-combines (5 + 3 inputs) feed one outer combine, so
    // every slot keeps its compile-time type. The seat-overrides flow is gone:
    // its only reader was the dead councilSeatDisplayNames field (ENC-623 R1).
    // The second sub-combine also carries the pending swap-default prompt
    // (ENC-633), folded in here so no new combine call site is added.
    val baseInputs =
        combine(
            reduceResultFlow,
            chatTelemetryCoordinator.responseStatsSheet,
            chatTelemetryCoordinator.chatStatsSheet,
            mutableModelOverrideSheetVisibleFlow(),
            modelOverrideSheetAssetsStateFlow(),
        ) { reduceResult, responseStatsSheet, chatStatsSheet, isSheetVisible, sheetAssets ->
            PendingConfirmationBaseInputs(
                reduceResult = reduceResult,
                responseStatsSheet = responseStatsSheet,
                chatStatsSheet = chatStatsSheet,
                isSheetVisible = isSheetVisible,
                sheetAssets = sheetAssets,
            )
        }
    val seatInputs =
        combine(
            chatInputCoordinator.councilSeatPickerSeat,
            chatInputCoordinator.pendingSeatDefault,
            chatInputCoordinator.pendingSwapDefault,
        ) { seatPickerSeat, pendingSeat, pendingSwap ->
            PendingDefaultInputs(
                seatPickerSeat = seatPickerSeat,
                pendingSeat = pendingSeat,
                pendingSwap = pendingSwap,
            )
        }
    return combine(baseInputs, seatInputs) { base, seat ->
        val selectedProvidedModelId =
            (chatInputCoordinator.selectedModelOverride.value as? ChatModelOverride.Provided)
                ?.configId
                ?.value
                ?.takeIf { id -> base.sheetAssets.providedAssets.any { it.modelId == id } }
        base.reduceResult.uiState.copy(
            responseStatsSheet = base.responseStatsSheet,
            chatStatsSheet = base.chatStatsSheet,
            isModelOverrideSheetVisible = base.isSheetVisible,
            modelOverrideSheetLocalAssets = base.sheetAssets.localAssets,
            modelOverrideSheetApiAssets = base.sheetAssets.apiAssets,
            modelOverrideSheetProvidedAssets = base.sheetAssets.providedAssets,
            modelOverrideSheetSelectedProvidedModelId = selectedProvidedModelId,
            councilSeatPicker =
                seat.seatPickerSeat?.let { seatStep ->
                    CouncilSeatPickerUi(seat = seatStep, slotLabel = seatStep.slotLabel())
                },
            pendingSeatDefaultPrompt =
                seat.pendingSeat?.let { pending ->
                    CouncilSeatDefaultPromptUi(
                        seat = pending.seat,
                        seatLabel = pending.seat.slotLabel(),
                        modelDisplayName = pending.override.displayName,
                    )
                },
            pendingSwapDefaultPrompt = seat.pendingSwap?.toPromptUi(),
        )
    }
}

private data class PendingConfirmationBaseInputs(
    val reduceResult: ChatUiStateReducer.ReduceResult,
    val responseStatsSheet: ResponseStatsSheetUiState,
    val chatStatsSheet: ChatStatsSheetUiState,
    val isSheetVisible: Boolean,
    val sheetAssets: ModelOverrideSheetAssets,
)

private data class PendingDefaultInputs(
    val seatPickerSeat: PipelineStepUi?,
    val pendingSeat: PendingCouncilSeatDefault?,
    val pendingSwap: PendingChatSwapDefault?,
)

private fun PendingChatSwapDefault.toPromptUi(): ChatSwapDefaultPromptUi =
    when (val picked = override) {
        is ChatModelOverride.Local ->
            ChatSwapDefaultPromptUi(
                modelDisplayName = picked.displayName,
                kind = ChatSwapDefaultKindUi.LOCAL,
                configId = picked.configId.value,
            )
        is ChatModelOverride.Api ->
            ChatSwapDefaultPromptUi(
                modelDisplayName = picked.displayName,
                kind = ChatSwapDefaultKindUi.API,
                configId = picked.configId.value,
            )
        is ChatModelOverride.Provided ->
            ChatSwapDefaultPromptUi(
                modelDisplayName = picked.displayName,
                kind = ChatSwapDefaultKindUi.PROVIDED,
                configId = picked.configId.value,
            )
    }

internal fun PipelineStepUi.slotLabel(): String =
    when (this) {
        PipelineStepUi.DRAFT_ONE -> "Draft One"
        PipelineStepUi.DRAFT_TWO -> "Draft Two"
        PipelineStepUi.SYNTHESIS -> "Synthesis"
        PipelineStepUi.FINAL -> "Final Review"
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
            chatErrorMessagesChannel().send(R.string.chat_prompt_too_large)
        }.launchIn(vmScope)

    inferenceOrchestrator.messageNotSavedFailures
        .onEach {
            chatErrorMessagesChannel().send(R.string.chat_response_not_saved)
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
