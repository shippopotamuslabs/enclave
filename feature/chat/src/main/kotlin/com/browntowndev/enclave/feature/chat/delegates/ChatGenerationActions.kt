package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.chatCoroutineExceptionHandler
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.ChatSessionFlows
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.FileAttachment
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.ChatCoreDeps
import com.browntowndev.enclave.feature.chat.ChatInputDeps
import com.browntowndev.enclave.feature.chat.ChatModeMapper
import com.browntowndev.enclave.feature.chat.ChatResponseModeMapper
import com.browntowndev.enclave.feature.chat.ChatToolDeps
import com.browntowndev.enclave.feature.chat.ChatUiDeps
import com.browntowndev.enclave.feature.chat.ChatUiState
import com.browntowndev.enclave.feature.chat.councilSeatOverridesBySlot
import com.browntowndev.enclave.feature.chat.MessageRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Callbacks and values the generation actions read from the owning ViewModel (ENC-1395). */
class ChatGenerationCallbacks(
    val initialChatIdProvider: () -> ChatId?,
    val uiState: () -> ChatUiState,
    val onStopTts: () -> Unit,
    val dismissModelOverrideSheet: () -> Unit,
    val sessionFlows: ChatSessionFlows,
    val clearNotices: () -> Unit,
)

/**
 * Generation lifecycle actions for [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395):
 * send, stop, navigation to an existing chat, new chat, outbound tool
 * confirmation. The transient failure-notice queue lives in
 * [ChatNoticeActions]; this class clears it on chat change via callbacks.
 */
class ChatGenerationActions(
    private val coreDeps: ChatCoreDeps,
    private val inputDeps: ChatInputDeps,
    private val uiDeps: ChatUiDeps,
    private val toolDeps: ChatToolDeps,
    private val scope: CoroutineScope,
    private val callbacks: ChatGenerationCallbacks,
) {
    private val sessionFlows: ChatSessionFlows
        get() = callbacks.sessionFlows

    private val inferenceOrchestrator: InferenceOrchestrator
        get() = inputDeps.inferenceOrchestrator

    private val chatInputCoordinator: ChatInputCoordinator
        get() = inputDeps.chatInputCoordinator

    private val speechInputCoordinator: SpeechInputCoordinator
        get() = inputDeps.speechInputCoordinator

    private val liveVoiceCoordinator: LiveVoiceCoordinator
        get() = uiDeps.liveVoiceCoordinator

    private val photoAttachmentPolicyResolver = uiDeps.photoAttachmentPolicyResolver

    private val errorHandler = toolDeps.errorHandler

    private val resolveOutboundToolConfirmation = toolDeps.resolveOutboundToolConfirmation

    private val getSelectedChatMode = coreDeps.getSelectedChatMode

    private val clearActiveChatTurnSnapshot = coreDeps.clearActiveChatTurnSnapshot

    fun stopGeneration() {
        val currentUiState = callbacks.uiState()
        if (!currentUiState.isGenerating || !currentUiState.canStop) {
            DebugLog.d(
                com.browntowndev.enclave.feature.chat.ChatViewModel.TAG,
                "stopGeneration ignored isGenerating=${currentUiState.isGenerating} canStop=${currentUiState.canStop}",
            )
            return
        }
        val activeTurnKey = sessionFlows.activeTurnKey.value ?: currentUiState.activeTurnKeyFromIndicator()
        // Signal only (ENC-1194 slice E): the owning session persists the
        // final content itself. The indicator fallback above keeps key
        // resolution working during the DB-lag window.
        inferenceOrchestrator.stopInference(
            scope = scope,
            activeTurnKey = activeTurnKey,
        )
    }

    fun onNavigationChatIdChanged(chatId: ChatId?) {
        val previousChatId = inferenceOrchestrator.currentChatId.value
        inferenceOrchestrator.syncActiveChatFromNavigation(chatId)
        // Seat overrides belong to one chat (ENC-623 R1): clear them (with the
        // pending picker/prompt state) only when navigation actually changes the
        // chat. Null navigation is a no-op in the orchestrator and clears nothing;
        // re-selecting the same chat keeps the picks.
        if (chatId != null && previousChatId != chatId) {
            chatInputCoordinator.clearCouncilSeatOverrides()
            chatInputCoordinator.clearPendingSwapDefault()
            // ENC-1073: notices belong to the chat that raised them.
            callbacks.clearNotices()
        }
    }

    fun createNewChat() {
        callbacks.onStopTts()
        liveVoiceCoordinator.cancel()
        speechInputCoordinator.stopListening()
        sessionFlows.activeTurnKey.value?.let { key ->
            // By message (ENC-1194 chomp): a council seat's snapshot lives
            // under the primary key, so clearing the seat key is a no-op.
            scope.launch { clearActiveChatTurnSnapshot.clearForMessage(key) }
        }
        inferenceOrchestrator.createNewChat()
        // ENC-1073: a new chat must not inherit the previous chat's notices.
        callbacks.clearNotices()
        chatInputCoordinator.clearInput()
        chatInputCoordinator.clearModelOverride()
        chatInputCoordinator.clearCouncilSeatOverrides()
        chatInputCoordinator.clearPendingSwapDefault()
        callbacks.dismissModelOverrideSheet()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val persistedMode = getSelectedChatMode().first()
            chatInputCoordinator.onModeChange(ChatModeMapper.run { persistedMode.toUi() })
        }
    }

    fun onSendMessage() {
        val input = chatInputCoordinator.inputText.value
        val fileText = chatInputCoordinator.selectedFileText.value
        val fileName = chatInputCoordinator.selectedFileName.value

        scope.launch(
            errorHandler.chatCoroutineExceptionHandler(
                "chat.message.send",
                "Failed to send message",
                "Could not send message. Please try again.",
            ),
        ) {
            if (!sessionFlows.hasConfiguredChatModel.first() && chatInputCoordinator.selectedModelOverride.value == null) {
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
                    seatOverrides = chatInputCoordinator.councilSeatOverridesBySlot(),
                )
            inferenceOrchestrator.sendMessage(
                scope = scope,
                request =
                    SendMessageRequest(
                        input = input,
                        responseMode = responseMode,
                        selectedImageUris = selectedImageUris,
                        fileAttachments = fileAttachments,
                        initialChatId = callbacks.initialChatIdProvider(),
                    ),
                onInputCleared = {
                    speechInputCoordinator.clearUndoState()
                    chatInputCoordinator.clearInput()
                },
            )
        }
    }

    fun onApproveOutboundToolConfirmation(requestId: String) {
        resolveOutboundToolConfirmation(requestId = requestId, approved = true)
    }

    fun onDenyOutboundToolConfirmation(requestId: String) {
        resolveOutboundToolConfirmation(requestId = requestId, approved = false)
    }

    private fun ChatUiState.activeTurnKeyFromIndicator(): ActiveChatTurnKey? {
        val chatId = chatId ?: return null
        val messageId = activeIndicatorMessageId ?: return null
        return messageId
            .takeIf { id ->
                messages.any { message -> message.id == id && message.role == MessageRole.Assistant }
            }?.let { id -> ActiveChatTurnKey(ChatId(chatId), MessageId(id)) }
    }
}
