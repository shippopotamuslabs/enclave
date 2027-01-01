package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.delegates.ChatModelAssignment

/** The four ChatScreen callback holders, built once at the route boundary. */
class ChatCallbackHolders(
    val messageCallbacks: ChatMessageCallbacks,
    val topBarCallbacks: ChatTopBarCallbacks,
    val dockCallbacks: ChatDockCallbacks,
    val overlayCallbacks: ChatOverlayCallbacks,
)

/** No-op holders for previews and screenshot samples, which render but never dispatch callbacks. */
internal fun noopChatCallbackHolders(): ChatCallbackHolders =
    ChatCallbackHolders(
        messageCallbacks =
            ChatMessageCallbacks(
                onEditMessage = {},
                onPlayAudio = {},
                onPauseAudio = {},
                onArtifactCardClick = { _, _ -> },
                onNavigateToStudio = { _, _, _, _ -> },
                onShareClick = {},
                onNavigateToSettings = {},
                onStatsClick = {},
            ),
        topBarCallbacks =
            ChatTopBarCallbacks(
                onModeChange = {},
                onOtherClick = {},
                onMenuClick = {},
                onNewChatClick = {},
                onViewChatStatsClick = {},
                onCodingEnvironmentClick = {},
                onWorkbenchClick = {},
            ),
        dockCallbacks =
            ChatDockCallbacks(
                onUndoDictationCleanup = {},
                onInputChange = {},
                onSendMessage = {},
                onStopGenerating = {},
                onRemoveImage = {},
                onClearFile = {},
                onMicClick = {},
                onStartLiveVoice = {},
                onShieldTap = {},
            ),
        overlayCallbacks =
            ChatOverlayCallbacks(
                onShareTurn = {},
                onShareFullChat = {},
                onDismissShareSheet = {},
                onDismissModelOverrideSheet = {},
                onModelOverrideSelected = {},
                onEndLiveVoice = {},
                onToggleLiveVoiceMute = {},
            ),
    )

internal fun chatMessageCallbacks(
    viewModel: ChatViewModel,
    nav: ChatRouteNavCallbacks,
    assignment: ChatModelAssignment,
    artifactCardClick: (String, ArtifactCardUiModel) -> Unit,
): ChatMessageCallbacks =
    ChatMessageCallbacks(
        onEditMessage = viewModel.chatInputActions::onEditMessage,
        onPlayAudio = viewModel.chatVoiceActions::onPlayTts,
        onPauseAudio = viewModel.chatVoiceActions::onPauseTts,
        onArtifactCardClick = artifactCardClick,
        onNavigateToStudio = nav.onNavigateToStudio,
        onShareClick = { viewModel.chatShareActions.onShareClick(MessageId(it)) },
        onNavigateToSettings = nav.onNavigateToSettings,
        onStatsClick = { viewModel.chatStatsActions.onResponseStatsClick(MessageId(it)) },
        onCouncilSeatClick = assignment::onCouncilSeatClick,
        onTurnErrorAction = { noticeId, action -> handleTurnErrorAction(viewModel, nav, noticeId, action) },
        onTurnErrorDismiss = viewModel.chatNoticeActions::dismissChatNoticeCard,
        onQueuedSteerClick = viewModel.chatSteerEditor::beginSteerEdit,
    )

internal fun chatTopBarCallbacks(
    viewModel: ChatViewModel,
    nav: ChatRouteNavCallbacks,
    assignment: ChatModelAssignment,
    cacSessionActions: CacSessionActions,
): ChatTopBarCallbacks =
    ChatTopBarCallbacks(
        onModeChange = viewModel.chatInputActions::onModeChange,
        onOtherClick = assignment::onOtherClick,
        onMenuClick = nav.onNavigateToHistory,
        onNewChatClick = { viewModel.chatGenerationActions.createNewChat(); nav.onNewChat() },
        onViewChatStatsClick = viewModel.chatStatsActions::onChatStatsClick,
        onCodingEnvironmentClick = cacSessionActions.onRemoteSessionClick,
        onWorkbenchClick = { viewModel.cacSessionActions.onCacWorkbenchClick(nav.onNavigateToWorkbench) },
    )

internal fun chatDockCallbacks(
    viewModel: ChatViewModel,
    shieldTap: () -> Unit,
): ChatDockCallbacks =
    ChatDockCallbacks(
        onUndoDictationCleanup = viewModel.chatInputActions::onUndoDictationCleanup,
        onInputChange = viewModel.chatInputActions::onInputChange,
        onSendMessage = { viewModel.chatGenerationActions.onSendMessage() },
        onStopGenerating = viewModel.chatGenerationActions::stopGeneration,
        onRemoveImage = viewModel.chatInputActions::removeImage,
        onClearFile = viewModel.chatInputActions::clearSelectedFile,
        onMicClick = viewModel.chatVoiceActions::onMicClick,
        onStartLiveVoice = viewModel.chatVoiceActions::onStartLiveVoice,
        onShieldTap = shieldTap,
        onImagesSelected = viewModel.chatInputActions::onImagesSelected,
        onFileSelected = viewModel.chatInputActions::onFileSelected,
        onSteerEditTextChange = viewModel.chatSteerEditor::onSteerEditTextChange,
        onSaveSteerEdit = viewModel.chatSteerEditor::saveSteerEdit,
        onCancelSteerEdit = viewModel.chatSteerEditor::cancelSteerEdit,
        onRemoveSteerFromQueue = viewModel.chatSteerEditor::removeSteerFromQueue,
    )

internal fun chatOverlayCallbacks(
    viewModel: ChatViewModel,
    assignment: ChatModelAssignment,
): ChatOverlayCallbacks =
    ChatOverlayCallbacks(
        onShareTurn = viewModel.chatShareActions::onShareTurn,
        onShareFullChat = viewModel.chatShareActions::onShareFullChat,
        onDismissShareSheet = viewModel.chatShareActions::onDismissShareSheet,
        onDismissModelOverrideSheet = assignment::onDismissModelOverrideSheet,
        onModelOverrideSelected = assignment::onModelOverrideSelected,
        onEndLiveVoice = viewModel.chatVoiceActions::onEndLiveVoice,
        onToggleLiveVoiceMute = viewModel.chatVoiceActions::onToggleMute,
        onDismissCouncilSeatPicker = assignment::onDismissCouncilSeatPicker,
        onCouncilSeatSelected = assignment::onCouncilSeatSelected,
        onConfirmSeatDefault = assignment::onConfirmSeatDefault,
        onDismissSeatDefault = assignment::onDismissSeatDefault,
        onConfirmSwapDefault = assignment::onConfirmSwapDefault,
        onDismissSwapDefault = assignment::onDismissSwapDefault,
    )

