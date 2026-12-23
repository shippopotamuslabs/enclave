package com.browntowndev.enclave.feature.chat

import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionBottomSheet
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackSlot
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.components.CacEnvironmentApprovalPrompt
import com.browntowndev.enclave.feature.chat.components.CacSessionBanner
import com.browntowndev.enclave.feature.chat.components.CacSessionChooserBottomSheet
import com.browntowndev.enclave.feature.chat.components.InputBar
import com.browntowndev.enclave.feature.chat.components.LiveVoiceOverlay
import com.browntowndev.enclave.feature.chat.components.ShareBottomSheet
import com.browntowndev.enclave.feature.chat.components.ShieldOverlay
import com.browntowndev.enclave.feature.chat.components.StreamingResponseHapticEffect
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ProvideDetailBottomSheet
import com.browntowndev.enclave.feature.chat.components.messagelist.MessageList
import com.browntowndev.enclave.feature.chat.components.messagelist.MessageListTopContentPadding

@Suppress("LongParameterList")
@Composable
fun ChatScreen(
    uiState: ChatUiState,
    onNavigateToHistory: () -> Unit,
    onNewChat: () -> Unit,
    onSendMessage: (String) -> Unit,
    onStopGenerating: () -> Unit,
    onModeChange: (ChatModeUi) -> Unit,
    onOtherClick: () -> Unit = {},
    onDismissModelOverrideSheet: () -> Unit = {},
    onModelOverrideSelected: (
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit = {},
    onStartLiveVoice: () -> Unit = {},
    onEndLiveVoice: () -> Unit = {},
    onToggleLiveVoiceMute: () -> Unit = {},
    onInputChange: (String) -> Unit,
    onUndoDictationCleanup: () -> Unit = {},
    onEditMessage: (String) -> Unit,
    onPlayAudio: (String) -> Unit,
    onPauseAudio: () -> Unit,
    onImagesSelected: (List<String>) -> Unit,
    onRemoveImage: (String) -> Unit,
    onFileSelected: (String?) -> Unit,
    onClearFile: () -> Unit,
    onShieldTap: () -> Unit,
    onMicClick: () -> Unit,
    onArtifactCardClick: (
        String,
        com.browntowndev.enclave.feature.chat.ArtifactCardUiModel,
    ) -> Unit = { _, _ -> },
    onNavigateToStudio: (
        ids: List<String>,
        uris: List<String>,
        types: List<String>,
        prompts: List<String>,
    ) -> Unit = { _, _, _, _ -> },
    onShareClick: (String) -> Unit = {},
    onShareTurn: () -> Unit = {},
    onShareFullChat: () -> Unit = {},
    onDismissShareSheet: () -> Unit = {},
    onStatsClick: (String) -> Unit = {},
    onViewChatStatsClick: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
    onNavigateToWorkbench: () -> Unit = {},
    optionalPackActions: InFeatureOptionalPackActions = InFeatureOptionalPackActions(),
    cacSessionActions: CacSessionActions = CacSessionActions(),
) {
    StreamingResponseHapticEffect(
        hapticsEnabled = uiState.hapticResponse,
        phase = uiState.responseHapticPhase,
        pulseKey = uiState.responseHapticPulseKey,
    )

    val launchers =
        rememberChatLaunchers(
            photoAttachmentMaxItems = uiState.photoAttachmentMaxItems,
            onImagesSelected = onImagesSelected,
            onFileSelected = onFileSelected,
        )
    val scaffoldArgs =
        ChatScreenArgs(
            launchers = launchers,
            messageCallbacks =
                ChatMessageCallbacks(
                    onEditMessage = onEditMessage, onPlayAudio = onPlayAudio,
                    onPauseAudio = onPauseAudio, onArtifactCardClick = onArtifactCardClick,
                    onNavigateToStudio = onNavigateToStudio, onShareClick = onShareClick,
                    onNavigateToSettings = onNavigateToSettings, onStatsClick = onStatsClick,
                ),
            topBarCallbacks =
                ChatTopBarCallbacks(
                    onModeChange = onModeChange, onOtherClick = onOtherClick,
                    onMenuClick = onNavigateToHistory, onNewChatClick = onNewChat,
                    onViewChatStatsClick = onViewChatStatsClick,
                    onCodingEnvironmentClick = cacSessionActions.onRemoteSessionClick,
                    onWorkbenchClick = onNavigateToWorkbench,
                ),
            cacSessionActions = cacSessionActions,
            optionalPackActions = optionalPackActions,
            dockCallbacks =
                ChatDockCallbacks(
                    onUndoDictationCleanup = onUndoDictationCleanup, onInputChange = onInputChange,
                    onSendMessage = onSendMessage, onStopGenerating = onStopGenerating,
                    onRemoveImage = onRemoveImage, onClearFile = onClearFile,
                    onMicClick = onMicClick, onStartLiveVoice = onStartLiveVoice,
                    onShieldTap = onShieldTap,
                ),
        )
    val overlayCallbacks =
        ChatOverlayCallbacks(
            onShareTurn = onShareTurn, onShareFullChat = onShareFullChat,
            onDismissShareSheet = onDismissShareSheet, onDismissModelOverrideSheet = onDismissModelOverrideSheet,
            onModelOverrideSelected = onModelOverrideSelected, onEndLiveVoice = onEndLiveVoice,
            onToggleLiveVoiceMute = onToggleLiveVoiceMute,
        )

    ProvideDetailBottomSheet {
        ChatScreenContent(
            uiState = uiState,
            args = scaffoldArgs,
            overlayCallbacks = overlayCallbacks,
            cacSessionActions = cacSessionActions,
        )
    }
}

private class ChatScreenArgs(
    val launchers: ChatLaunchers,
    val messageCallbacks: ChatMessageCallbacks,
    val topBarCallbacks: ChatTopBarCallbacks,
    val cacSessionActions: CacSessionActions,
    val optionalPackActions: InFeatureOptionalPackActions,
    val dockCallbacks: ChatDockCallbacks,
)

private class ChatOverlayCallbacks(
    val onShareTurn: () -> Unit,
    val onShareFullChat: () -> Unit,
    val onDismissShareSheet: () -> Unit,
    val onDismissModelOverrideSheet: () -> Unit,
    val onModelOverrideSelected: (
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
    val onEndLiveVoice: () -> Unit,
    val onToggleLiveVoiceMute: () -> Unit,
)

@Composable
private fun ChatScreenContent(
    uiState: ChatUiState,
    args: ChatScreenArgs,
    overlayCallbacks: ChatOverlayCallbacks,
    cacSessionActions: CacSessionActions,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        ChatScreenScaffold(uiState = uiState, args = args)
        ChatOverlays(
            uiState = uiState,
            cacSessionActions = cacSessionActions,
            onShareTurn = overlayCallbacks.onShareTurn,
            onShareFullChat = overlayCallbacks.onShareFullChat,
            onDismissShareSheet = overlayCallbacks.onDismissShareSheet,
            onDismissModelOverrideSheet = overlayCallbacks.onDismissModelOverrideSheet,
            onModelOverrideSelected = overlayCallbacks.onModelOverrideSelected,
            onEndLiveVoice = overlayCallbacks.onEndLiveVoice,
            onToggleLiveVoiceMute = overlayCallbacks.onToggleLiveVoiceMute,
        )
    }
}

private class ChatLaunchers(
    val singleImageLauncher:
        ManagedActivityResultLauncher<
            PickVisualMediaRequest,
            android.net.Uri?,
        >,
    val multipleImageLauncher:
        ManagedActivityResultLauncher<
            PickVisualMediaRequest,
            List<android.net.Uri>,
        >,
    val fileLauncher:
        ManagedActivityResultLauncher<Array<String>, android.net.Uri?>,
)

@Composable
private fun rememberChatLaunchers(
    photoAttachmentMaxItems: Int,
    onImagesSelected: (List<String>) -> Unit,
    onFileSelected: (String?) -> Unit,
): ChatLaunchers {
    val singleImagePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
            onImagesSelected(listOfNotNull(uri?.toString()))
        }
    val multipleImagePickerLauncher =
        rememberLauncherForActivityResult(
            contract =
                ActivityResultContracts.PickMultipleVisualMedia(
                    maxItems = photoAttachmentMaxItems.coerceAtLeast(2),
                ),
        ) { uris ->
            onImagesSelected(uris.map { it.toString() })
        }
    val filePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            onFileSelected(uri?.toString())
        }
    return ChatLaunchers(
        singleImageLauncher = singleImagePickerLauncher,
        multipleImageLauncher = multipleImagePickerLauncher,
        fileLauncher = filePickerLauncher,
    )
}

private fun chatImageAttachAction(
    launchers: ChatLaunchers,
    maxItems: Int,
): () -> Unit = {
    launchImagePicker(
        maxItems = maxItems,
        launchSingle = {
            launchers.singleImageLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        launchMultiple = {
            launchers.multipleImageLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
    )
}

private fun chatFileAttachAction(launchers: ChatLaunchers): () -> Unit = {
    launchers.fileLauncher.launch(
        arrayOf(
            "text/*",
            "application/json",
            "application/xml",
            "application/javascript",
            "application/x-yaml",
            "application/toml",
        ),
    )
}

private class ChatMessageCallbacks(
    val onEditMessage: (String) -> Unit,
    val onPlayAudio: (String) -> Unit,
    val onPauseAudio: () -> Unit,
    val onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit,
    val onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    val onShareClick: (String) -> Unit,
    val onNavigateToSettings: () -> Unit,
    val onStatsClick: (String) -> Unit,
)

private class ChatTopBarCallbacks(
    val onModeChange: (ChatModeUi) -> Unit,
    val onOtherClick: () -> Unit,
    val onMenuClick: () -> Unit,
    val onNewChatClick: () -> Unit,
    val onViewChatStatsClick: () -> Unit,
    val onCodingEnvironmentClick: () -> Unit,
    val onWorkbenchClick: () -> Unit,
)

private class ChatDockCallbacks(
    val onUndoDictationCleanup: () -> Unit,
    val onInputChange: (String) -> Unit,
    val onSendMessage: (String) -> Unit,
    val onStopGenerating: () -> Unit,
    val onRemoveImage: (String) -> Unit,
    val onClearFile: () -> Unit,
    val onMicClick: () -> Unit,
    val onStartLiveVoice: () -> Unit,
    val onShieldTap: () -> Unit,
)

@Composable
private fun ChatScreenScaffold(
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
private fun androidx.compose.foundation.layout.ColumnScope.ChatMessageArea(
    uiState: ChatUiState,
    topPadding: androidx.compose.ui.unit.Dp,
    optionalPackActions: InFeatureOptionalPackActions,
    onShieldTap: () -> Unit,
    callbacks: ChatMessageCallbacks,
) {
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
            activeToolCallBanner = uiState.activeToolCallBanner,
            activeIndicatorMessageId = uiState.activeIndicatorMessageId,
            hasTtsProviderAssigned = uiState.hasTtsProviderAssigned,
            isPlayingTts = uiState.isPlayingTts,
            isLoadingTts = uiState.isLoadingTts,
            isPausedTts = uiState.isPausedTts,
            isChatModelConfigured = uiState.isChatModelConfigured || uiState.isReadOnly,
            chatMode = uiState.selectedMode,
            onEditMessage = callbacks.onEditMessage,
            onPlayAudio = callbacks.onPlayAudio,
            onPauseAudio = callbacks.onPauseAudio,
            onArtifactCardClick = callbacks.onArtifactCardClick,
            onNavigateToStudio = callbacks.onNavigateToStudio,
            onShareClick = callbacks.onShareClick,
            onNavigateToSettings = callbacks.onNavigateToSettings,
            onStatsClick = callbacks.onStatsClick,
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
private fun ChatShieldOverlayIfPresent(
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

private fun launchImagePicker(
    maxItems: Int,
    launchSingle: () -> Unit,
    launchMultiple: () -> Unit,
) {
    if (maxItems > 1) {
        launchMultiple()
    } else {
        launchSingle()
    }
}

private data class ChatInputDockArgs(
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
)

@Composable
private fun ChatInputDock(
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
            onStopClick = chatInputDockArgs.cacSessionActions.onSessionStopClick,
            onDismiss = chatInputDockArgs.cacSessionActions.onSessionBannerDismiss,
            onDiffClick = chatInputDockArgs.cacSessionActions.onWorkingDiffClick,
            onPrClick = chatInputDockArgs.cacSessionActions.onPullRequestClick,
        )
        InputBar(
            modifier = Modifier.fillMaxWidth(),
            inputText = chatInputDockArgs.uiState.inputText,
            speechState = chatInputDockArgs.uiState.speechState,
            showUndoDictationCleanup = chatInputDockArgs.uiState.canUndoDictationCleanup,
            onUndoDictationCleanup = chatInputDockArgs.onUndoDictationCleanup,
            selectedImageUris = chatInputDockArgs.uiState.selectedImageUris,
            selectedFileName = chatInputDockArgs.uiState.selectedFileName,
            isPhotoAttachmentEnabled = chatInputDockArgs.uiState.isPhotoAttachmentEnabled,
            photoAttachmentMaxItems = chatInputDockArgs.uiState.photoAttachmentMaxItems,
            photoAttachmentDisabledReason = chatInputDockArgs.uiState.photoAttachmentDisabledReason,
            isGenerating = chatInputDockArgs.uiState.isGenerating,
            canStop = chatInputDockArgs.uiState.canStop,
            isGlobalInferenceBlocked =
                chatInputDockArgs.uiState.isGlobalInferenceBlocked || !chatInputDockArgs.uiState.isChatModelConfigured,
            isLiveVoiceEnabled = chatInputDockArgs.uiState.hasLiveVoiceProviderAssigned && chatInputDockArgs.uiState.isChatModelConfigured,
            onInputChange = chatInputDockArgs.onInputChange,
            onSend = chatInputDockArgs.onSendMessage,
            onStopGenerating = chatInputDockArgs.onStopGenerating,
            onImageAttach = chatInputDockArgs.onImageAttach,
            onFileAttach = chatInputDockArgs.onFileAttach,
            onClearImage = chatInputDockArgs.onRemoveImage,
            onClearFile = chatInputDockArgs.onClearFile,
            onMicClick = chatInputDockArgs.onMicClick,
            onLiveVoiceClick = chatInputDockArgs.onStartLiveVoice,
        )
    }
}

@Composable
private fun ChatOverlays(
    uiState: ChatUiState,
    cacSessionActions: CacSessionActions,
    onShareTurn: () -> Unit,
    onShareFullChat: () -> Unit,
    onDismissShareSheet: () -> Unit,
    onDismissModelOverrideSheet: () -> Unit,
    onModelOverrideSelected: (
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
    onEndLiveVoice: () -> Unit,
    onToggleLiveVoiceMute: () -> Unit,
) {
    ShareBottomSheet(
        shareState = uiState.shareState,
        onShareTurn = onShareTurn,
        onShareFullChat = onShareFullChat,
        onDismiss = onDismissShareSheet,
    )

    uiState.cacSession.chooser?.let { chooser ->
        CacSessionChooserBottomSheet(
            chooser = chooser,
            onEnvironmentSelected = cacSessionActions.onChooserEnvironmentSelected,
            onStartClick = cacSessionActions.onChooserStartClick,
            onDismiss = cacSessionActions.onChooserDismiss,
            repoPickerActions = cacSessionActions.repoPickerActions,
            onSearchQueryChange = cacSessionActions.onChooserSearchQueryChange,
            onFromGitHubClick = cacSessionActions.onFromGitHubClick,
            onRepoPickerBack = cacSessionActions.onRepoPickerBack,
            onRepoPickerContinueClick = cacSessionActions.onRepoPickerContinueClick,
            onManualEnvironmentClick = cacSessionActions.onManualEnvironmentClick,
            onChooserResume = cacSessionActions.onChooserResume,
            onRetryEnvironmentsLoad = cacSessionActions.onChooserRetryEnvironmentsLoad,
        )
    }

    if (uiState.isModelOverrideSheetVisible) {
        AssignmentSelectionBottomSheet(
            slotLabel = "Other",
            localAssets = uiState.modelOverrideSheetLocalAssets,
            apiAssets = uiState.modelOverrideSheetApiAssets,
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            onDismiss = onDismissModelOverrideSheet,
            onSelect = onModelOverrideSelected,
        )
    }

    if (uiState.liveVoiceState !is LiveVoiceUiState.Idle) {
        LiveVoiceOverlay(
            modifier = Modifier.fillMaxSize(),
            state = uiState.liveVoiceState,
            onEnd = onEndLiveVoice,
            onToggleMute = onToggleLiveVoiceMute,
        )
    }
}
