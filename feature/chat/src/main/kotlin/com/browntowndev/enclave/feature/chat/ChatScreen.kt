package com.browntowndev.enclave.feature.chat

import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.feature.chat.components.StreamingResponseHapticEffect
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ProvideDetailBottomSheet
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction

@Composable
fun ChatScreen(
    uiState: ChatUiState,
    callbacks: ChatCallbackHolders,
    sessionActions: ChatScreenSessionActions = ChatScreenSessionActions(),
) {
    StreamingResponseHapticEffect(
        hapticsEnabled = uiState.hapticResponse,
        phase = uiState.responseHapticPhase,
    )

    val launchers =
        rememberChatLaunchers(
            photoAttachmentMaxItems = uiState.photoAttachmentMaxItems,
            onImagesSelected = callbacks.dockCallbacks.onImagesSelected,
            onFileSelected = callbacks.dockCallbacks.onFileSelected,
        )

    // Callback holders are built once at the route boundary; this screen
    // only pairs them with its launchers, so no remember key list here can
    // leave a stale lambda behind.
    val scaffoldArgs =
        ChatScreenArgs(
            launchers = launchers,
            messageCallbacks = callbacks.messageCallbacks,
            topBarCallbacks = callbacks.topBarCallbacks,
            cacSessionActions = sessionActions.cacSessionActions,
            optionalPackActions = sessionActions.optionalPackActions,
            dockCallbacks = callbacks.dockCallbacks,
        )

    ProvideDetailBottomSheet {
        ChatScreenContent(
            uiState = uiState,
            args = scaffoldArgs,
            overlayCallbacks = callbacks.overlayCallbacks,
            cacSessionActions = sessionActions.cacSessionActions,
        )
    }
}

/** Session-action bundles ChatScreen forwards to the scaffold and overlays. */
class ChatScreenSessionActions(
    val cacSessionActions: CacSessionActions = CacSessionActions(),
    val optionalPackActions: InFeatureOptionalPackActions = InFeatureOptionalPackActions(),
)

internal class ChatScreenArgs(
    val launchers: ChatLaunchers,
    val messageCallbacks: ChatMessageCallbacks,
    val topBarCallbacks: ChatTopBarCallbacks,
    val cacSessionActions: CacSessionActions,
    val optionalPackActions: InFeatureOptionalPackActions,
    val dockCallbacks: ChatDockCallbacks,
)

// ENC-1437 (LongParameterList, kept): already-grouped overlay callback holder mirroring ChatScreen's kept hoisted surface; further grouping would hide its distinct sheet actions.
@Suppress("LongParameterList")
class ChatOverlayCallbacks(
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
        ChatOverlays(uiState = uiState, cacSessionActions = cacSessionActions, overlayCallbacks = overlayCallbacks)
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
    return remember(singleImagePickerLauncher, multipleImagePickerLauncher, filePickerLauncher) {
        ChatLaunchers(
            singleImageLauncher = singleImagePickerLauncher,
            multipleImageLauncher = multipleImagePickerLauncher,
            fileLauncher = filePickerLauncher,
        )
    }
}

internal fun launchImagePicker(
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

// ENC-1437 (LongParameterList, kept): already-grouped message callback holder; splitting its per-action lambdas would scatter the single ChatScreen construction site.
@Suppress("LongParameterList")
class ChatMessageCallbacks(
    val onEditMessage: (String) -> Unit,
    val onPlayAudio: (String) -> Unit,
    val onPauseAudio: () -> Unit,
    val onArtifactCardClick: (String, ArtifactCardUiModel) -> Unit,
    val onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    val onShareClick: (String) -> Unit,
    val onNavigateToSettings: () -> Unit,
    val onStatsClick: (String) -> Unit,
    val onCouncilSeatClick: (PipelineStepUi) -> Unit = {},
    val onTurnErrorAction: (Long, ChatTurnErrorAction) -> Unit = { _, _ -> },
    val onTurnErrorDismiss: (Long) -> Unit = {},
    val onQueuedSteerClick: (String) -> Unit = {},
)

// ENC-1437 (LongParameterList, kept): already-grouped top-bar callback holder; splitting its 7 distinct actions into sub-bundles would only scatter the single construction site.
@Suppress("LongParameterList")
class ChatTopBarCallbacks(
    val onModeChange: (ChatModeUi) -> Unit,
    val onOtherClick: () -> Unit,
    val onMenuClick: () -> Unit,
    val onNewChatClick: () -> Unit,
    val onViewChatStatsClick: () -> Unit,
    val onCodingEnvironmentClick: () -> Unit,
    val onWorkbenchClick: () -> Unit,
)

// ENC-1437 (LongParameterList, kept): already-grouped dock callback holder; its 11 input/steer lambdas are the distinct actions InputBar dispatches.
@Suppress("LongParameterList")
class ChatDockCallbacks(
    val onUndoDictationCleanup: () -> Unit,
    val onInputChange: (String) -> Unit,
    val onSendMessage: (String) -> Unit,
    val onStopGenerating: () -> Unit,
    val onRemoveImage: (String) -> Unit,
    val onClearFile: () -> Unit,
    val onMicClick: () -> Unit,
    val onStartLiveVoice: () -> Unit,
    val onShieldTap: () -> Unit,
    val onImagesSelected: (List<String>) -> Unit = {},
    val onFileSelected: (String?) -> Unit = {},
    val onSteerEditTextChange: (String) -> Unit = {},
    val onSaveSteerEdit: () -> Unit = {},
    val onCancelSteerEdit: () -> Unit = {},
    val onRemoveSteerFromQueue: () -> Unit = {},
)
