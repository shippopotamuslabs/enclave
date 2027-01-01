package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackSlot
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.feature.chat.components.CacEnvironmentApprovalPrompt
import com.browntowndev.enclave.feature.chat.components.CacSessionBanner
import com.browntowndev.enclave.feature.chat.components.CacSessionBannerCallbacks
import com.browntowndev.enclave.feature.chat.components.InputBar
import com.browntowndev.enclave.feature.chat.components.ShieldOverlay
import com.browntowndev.enclave.feature.chat.components.messagelist.MessageList
import com.browntowndev.enclave.feature.chat.components.messagelist.MessageListTopContentPadding

@Composable
internal fun ChatScreenScaffold(
    uiState: ChatUiState,
    args: ChatScreenArgs,
) {
    // Glass-host route (ENC-423, ENC-421 seam): with an EnclaveGlassHost
    // above (ChatNavGraph) and the Tonal family, the content column is
    // the shared haze source and ChatTopBar glazes over the message
    // list scrolling beneath it; without a host (previews) or under
    // Neo the seam stays inactive and the bar renders solid in-flow.
    // The input dock rides the bottomBar slot: content padding comes
    // from the scaffold's measured chrome (GlassChromePadding), and
    // UniversalInputBar renders its glass bottom-bar treatment under
    // the same host gate.
    EnclaveTabScaffold(
        topBar = {
            ChatTopBar(
                selectedMode = uiState.selectedMode,
                selectedModeModelName = uiState.selectedModeModelName,
                selectedModeSource = uiState.selectedModeSource,
                modeModelNames = uiState.modeModelNames,
                onModeChange = args.topBarCallbacks.onModeChange,
                onOtherClick = args.topBarCallbacks.onOtherClick,
                onMenuClick = args.topBarCallbacks.onMenuClick,
                onNewChatClick = args.topBarCallbacks.onNewChatClick,
                onViewChatStatsClick = args.topBarCallbacks.onViewChatStatsClick,
                codingEnvironmentMenu = uiState.codingEnvironmentMenu,
                onCodingEnvironmentClick = args.topBarCallbacks.onCodingEnvironmentClick,
                onWorkbenchClick = args.topBarCallbacks.onWorkbenchClick,
            )
        },
        bottomBar = {
            if (!uiState.isReadOnly) {
                ChatInputDock(
                    chatInputDockArgs = ChatInputDockArgs(
                        uiState = uiState,
                        cacSessionActions = args.cacSessionActions,
                        onUndoDictationCleanup = args.dockCallbacks.onUndoDictationCleanup,
                        onInputChange = args.dockCallbacks.onInputChange,
                        onSendMessage = args.dockCallbacks.onSendMessage,
                        onStopGenerating = args.dockCallbacks.onStopGenerating,
                        onRemoveImage = args.dockCallbacks.onRemoveImage,
                        onClearFile = args.dockCallbacks.onClearFile,
                        onMicClick = args.dockCallbacks.onMicClick,
                        onStartLiveVoice = args.dockCallbacks.onStartLiveVoice,
                        onImageAttach = chatImageAttachAction(
                        launchers = args.launchers,
                        maxItems = uiState.photoAttachmentMaxItems,
                    ),
                        onFileAttach = chatFileAttachAction(args.launchers),
                        onSteerEditTextChange = args.dockCallbacks.onSteerEditTextChange,
                        onSaveSteerEdit = args.dockCallbacks.onSaveSteerEdit,
                        onCancelSteerEdit = args.dockCallbacks.onCancelSteerEdit,
                        onRemoveSteerFromQueue = args.dockCallbacks.onRemoveSteerFromQueue,
                    ),
                )
            }
        },
        overlayTopBar = true,
        horizontalPadding = 0.dp,
    ) { chrome ->
        ChatMessageArea(
            uiState = uiState,
            topPadding = chrome.top,
            optionalPackActions = args.optionalPackActions,
            onShieldTap = args.dockCallbacks.onShieldTap,
            callbacks = args.messageCallbacks,
        )
    }
}

@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.ChatMessageArea(
    uiState: ChatUiState,
    topPadding: androidx.compose.ui.unit.Dp,
    optionalPackActions: InFeatureOptionalPackActions,
    onShieldTap: () -> Unit,
    callbacks: ChatMessageCallbacks,
) {
    val turnErrorsByMessageId =
        remember(uiState.pendingNotices) {
            uiState.pendingNotices
                .mapNotNull { notice -> notice.targetMessageId?.let { it to notice.toRowUi() } }
                .toMap()
        }
    // Message area — shrinks via weight(1f) when keyboard opens.
    // Under the glazed overlay the list's top content padding grows
    // by the measured chrome clearance so the first row rests below
    // the bar at scroll-top and scrolls beneath it afterwards.
    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        MessageList(
            modifier = Modifier.fillMaxSize(),
            topContentPadding = MessageListTopContentPadding + topPadding,
            messages = uiState.messages,
            hasActiveIndicator = uiState.hasActiveIndicator,
            hasTtsProviderAssigned = uiState.hasTtsProviderAssigned,
            isPlayingTts = uiState.isPlayingTts,
            isLoadingTts = uiState.isLoadingTts,
            isPausedTts = uiState.isPausedTts,
            chatModelConfiguration =
                if (uiState.isReadOnly) ChatModelConfigurationUi.CONFIGURED else uiState.chatModelConfiguration,
            chatMode = uiState.selectedMode,
            onEditMessage = callbacks.onEditMessage,
            onPlayAudio = callbacks.onPlayAudio,
            onPauseAudio = callbacks.onPauseAudio,
            onArtifactCardClick = callbacks.onArtifactCardClick,
            onNavigateToStudio = callbacks.onNavigateToStudio,
            onShareClick = callbacks.onShareClick,
            onNavigateToSettings = callbacks.onNavigateToSettings,
            onStatsClick = callbacks.onStatsClick,
            onCouncilSeatClick = callbacks.onCouncilSeatClick,
            turnErrorsByMessageId = turnErrorsByMessageId,
            onTurnErrorAction = callbacks.onTurnErrorAction,
            onTurnErrorDismiss = callbacks.onTurnErrorDismiss,
            queuedSteers = uiState.queuedSteers,
            steerEditId = uiState.steerEdit?.steerId,
            onQueuedSteerClick = callbacks.onQueuedSteerClick,
        )
        InFeatureOptionalPackSlot(
            prompt = uiState.optionalPackPrompt,
            actions = optionalPackActions,
            topPadding = topPadding,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        ChatShieldOverlayIfPresent(
            shieldReason = uiState.shieldReason,
            topPadding = topPadding,
            onTap = onShieldTap,
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
}

@Composable
internal fun ChatShieldOverlayIfPresent(
    shieldReason: String?,
    topPadding: androidx.compose.ui.unit.Dp,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (shieldReason != null) {
        ShieldOverlay(
            modifier = modifier.padding(top = topPadding + 16.dp, end = 16.dp),
            reason = shieldReason,
            onTap = onTap,
        )
    }
}

internal data class ChatInputDockArgs(
    val uiState: ChatUiState,
    val cacSessionActions: CacSessionActions,
    val onUndoDictationCleanup: () -> Unit,
    val onInputChange: (String) -> Unit,
    val onSendMessage: (String) -> Unit,
    val onStopGenerating: () -> Unit,
    val onRemoveImage: (String) -> Unit,
    val onClearFile: () -> Unit,
    val onMicClick: () -> Unit,
    val onStartLiveVoice: () -> Unit,
    val onImageAttach: () -> Unit,
    val onFileAttach: () -> Unit,
    val onSteerEditTextChange: (String) -> Unit = {},
    val onSaveSteerEdit: () -> Unit = {},
    val onCancelSteerEdit: () -> Unit = {},
    val onRemoveSteerFromQueue: () -> Unit = {},
)

@Composable
internal fun ChatInputDock(
    chatInputDockArgs: ChatInputDockArgs,
) {
    Column {
        chatInputDockArgs.uiState.cacSession.pendingEnvironmentApproval?.let { prompt ->
            CacEnvironmentApprovalPrompt(
                prompt = prompt,
                onGoToApproval = { chatInputDockArgs.cacSessionActions.onEnvironmentApprovalClick(prompt.environmentName) },
            )
        }
        CacSessionBanner(
            banner = chatInputDockArgs.uiState.cacSession.banner,
            callbacks =
                CacSessionBannerCallbacks(
                    onStopClick = chatInputDockArgs.cacSessionActions.onSessionStopClick,
                    onDismiss = chatInputDockArgs.cacSessionActions.onSessionBannerDismiss,
                    onChangesClick = chatInputDockArgs.cacSessionActions.onChangesClick,
                    onPrClick = chatInputDockArgs.cacSessionActions.onPrsClick,
                    onStepsClick = chatInputDockArgs.cacSessionActions.onStepsClick,
                ),
        )
        InputBar(
            modifier = Modifier.fillMaxWidth(),
            inputText = chatInputDockArgs.uiState.inputText,
            speechState = chatInputDockArgs.uiState.speechState,
            dictationNotices = chatInputDockArgs.uiState.dictationNotices,
            onUndoDictationCleanup = chatInputDockArgs.onUndoDictationCleanup,
            selectedImageUris = chatInputDockArgs.uiState.selectedImageUris,
            selectedFileName = chatInputDockArgs.uiState.selectedFileName,
            isPhotoAttachmentEnabled = chatInputDockArgs.uiState.isPhotoAttachmentEnabled,
            photoAttachmentMaxItems = chatInputDockArgs.uiState.photoAttachmentMaxItems,
            photoAttachmentDisabledReason = chatInputDockArgs.uiState.photoAttachmentDisabledReason,
            isGenerating = chatInputDockArgs.uiState.isGenerating,
            canStop = chatInputDockArgs.uiState.canStop,
            isGlobalInferenceBlocked =
                chatInputDockArgs.uiState.isGlobalInferenceBlocked ||
                    chatInputDockArgs.uiState.chatModelConfiguration != ChatModelConfigurationUi.CONFIGURED,
            isLiveVoiceEnabled =
                chatInputDockArgs.uiState.hasLiveVoiceProviderAssigned &&
                    chatInputDockArgs.uiState.chatModelConfiguration == ChatModelConfigurationUi.CONFIGURED,
            onInputChange = chatInputDockArgs.onInputChange,
            onSend = chatInputDockArgs.onSendMessage,
            onStopGenerating = chatInputDockArgs.onStopGenerating,
            onImageAttach = chatInputDockArgs.onImageAttach,
            onFileAttach = chatInputDockArgs.onFileAttach,
            onClearImage = chatInputDockArgs.onRemoveImage,
            onClearFile = chatInputDockArgs.onClearFile,
            onMicClick = chatInputDockArgs.onMicClick,
            onLiveVoiceClick = chatInputDockArgs.onStartLiveVoice,
            steerEdit = chatInputDockArgs.uiState.steerEdit,
            steerEditPosition = steerEditPosition(chatInputDockArgs.uiState),
            steerEditTotal = chatInputDockArgs.uiState.queuedSteers.size,
            onSteerEditTextChange = chatInputDockArgs.onSteerEditTextChange,
            onSaveSteerEdit = chatInputDockArgs.onSaveSteerEdit,
            onCancelSteerEdit = chatInputDockArgs.onCancelSteerEdit,
            onRemoveSteerFromQueue = chatInputDockArgs.onRemoveSteerFromQueue,
        )
    }
}

/** Live 1-based position of the editing steer in the queue (ENC-1355); 0 when not editing. */
private fun steerEditPosition(uiState: ChatUiState): Int {
    val steerId = uiState.steerEdit?.steerId ?: return 0
    val index = uiState.queuedSteers.indexOfFirst { queued -> queued.id == steerId }
    return if (index >= 0) index + 1 else 0
}
