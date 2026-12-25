package com.browntowndev.enclave.feature.chat

import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.feature.chat.components.StreamingResponseHapticEffect
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ProvideDetailBottomSheet

// ENC-943 (LongMethod, 64 lines): Compose screen body: declarative layout in reading order.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongParameterList", "LongMethod")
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
    onCouncilSeatClick: (PipelineStepUi) -> Unit = {},
    onDismissCouncilSeatPicker: () -> Unit = {},
    onCouncilSeatSelected: (
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit = {},
    onConfirmSeatDefault: () -> Unit = {},
    onDismissSeatDefault: () -> Unit = {},
    onConfirmSwapDefault: () -> Unit = {},
    onDismissSwapDefault: () -> Unit = {},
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
    onNoticeRetry: (noticeId: Long) -> Unit = {},
    onNoticeUpgrade: (noticeId: Long) -> Unit = {},
    onNoticeDismiss: (noticeId: Long) -> Unit = {},
    // Preview/screenshot-only seam (ENC-1073): when set, the snackbar host
    // slot renders the notice directly with this fake data. Production
    // routes pass nothing and use the single SnackbarHost owner below.
    previewNoticeSnackbarData: SnackbarData? = null,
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
    // ENC-1073: one native snackbar host owned by this screen. Queued
    // notices show one at a time in arrival order; each is consumed when
    // its snackbar dismisses (Ok, Retry, Upgrade, timeout, or swipe).
    val snackbarHostState = remember { SnackbarHostState() }
    val showingNotice = uiState.pendingNotices.firstOrNull()
    LaunchedEffect(showingNotice?.id) {
        if (previewNoticeSnackbarData != null) return@LaunchedEffect
        val notice = showingNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = notice.message, duration = SnackbarDuration.Long)
        onNoticeDismiss(notice.id)
    }

    val scaffoldArgs =
        ChatScreenArgs(
            launchers = launchers,
            noticeHolder =
                ChatNoticeSnackbarHolder(
                    hostState = snackbarHostState,
                    showingNotice = showingNotice,
                    callbacks =
                        ChatNoticeCallbacks(
                            onRetry = onNoticeRetry,
                            onUpgrade = onNoticeUpgrade,
                            onDismiss = onNoticeDismiss,
                        ),
                    previewSnackbarData = previewNoticeSnackbarData,
                ),
            messageCallbacks =
                ChatMessageCallbacks(
                    onEditMessage = onEditMessage, onPlayAudio = onPlayAudio,
                    onPauseAudio = onPauseAudio, onArtifactCardClick = onArtifactCardClick,
                    onNavigateToStudio = onNavigateToStudio, onShareClick = onShareClick,
                    onNavigateToSettings = onNavigateToSettings, onStatsClick = onStatsClick,
                    onCouncilSeatClick = onCouncilSeatClick,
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
            onDismissCouncilSeatPicker = onDismissCouncilSeatPicker,
            onCouncilSeatSelected = onCouncilSeatSelected,
            onConfirmSeatDefault = onConfirmSeatDefault,
            onDismissSeatDefault = onDismissSeatDefault,
            onConfirmSwapDefault = onConfirmSwapDefault,
            onDismissSwapDefault = onDismissSwapDefault,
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

// ENC-943 (LongParameterList, 11 params): Compose hoisting holder; the ENC-1073
// snackbar host fields ride along so scaffold params stay bounded.
@Suppress("LongParameterList")
internal class ChatScreenArgs(
    val launchers: ChatLaunchers,
    val noticeHolder: ChatNoticeSnackbarHolder,
    val messageCallbacks: ChatMessageCallbacks,
    val topBarCallbacks: ChatTopBarCallbacks,
    val cacSessionActions: CacSessionActions,
    val optionalPackActions: InFeatureOptionalPackActions,
    val dockCallbacks: ChatDockCallbacks,
)

// ENC-943 (LongParameterList, 13 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
    val onDismissCouncilSeatPicker: () -> Unit = {},
    val onCouncilSeatSelected: (
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit = {},
    val onConfirmSeatDefault: () -> Unit = {},
    val onDismissSeatDefault: () -> Unit = {},
    val onConfirmSwapDefault: () -> Unit = {},
    val onDismissSwapDefault: () -> Unit = {},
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
            onDismissCouncilSeatPicker = overlayCallbacks.onDismissCouncilSeatPicker,
            onCouncilSeatSelected = overlayCallbacks.onCouncilSeatSelected,
            onConfirmSeatDefault = overlayCallbacks.onConfirmSeatDefault,
            onDismissSeatDefault = overlayCallbacks.onDismissSeatDefault,
            onConfirmSwapDefault = overlayCallbacks.onConfirmSwapDefault,
            onDismissSwapDefault = overlayCallbacks.onDismissSwapDefault,
        )
    }
}

internal class ChatLaunchers(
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

internal fun chatImageAttachAction(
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

internal fun chatFileAttachAction(launchers: ChatLaunchers): () -> Unit = {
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

// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class ChatMessageCallbacks(
    val onEditMessage: (String) -> Unit,
    val onPlayAudio: (String) -> Unit,
    val onPauseAudio: () -> Unit,
    val onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit,
    val onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    val onShareClick: (String) -> Unit,
    val onNavigateToSettings: () -> Unit,
    val onStatsClick: (String) -> Unit,
    val onCouncilSeatClick: (PipelineStepUi) -> Unit = {},
)

// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class ChatTopBarCallbacks(
    val onModeChange: (ChatModeUi) -> Unit,
    val onOtherClick: () -> Unit,
    val onMenuClick: () -> Unit,
    val onNewChatClick: () -> Unit,
    val onViewChatStatsClick: () -> Unit,
    val onCodingEnvironmentClick: () -> Unit,
    val onWorkbenchClick: () -> Unit,
)

// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class ChatDockCallbacks(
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
