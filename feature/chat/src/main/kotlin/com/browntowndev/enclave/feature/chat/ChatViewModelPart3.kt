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
 * Generation lifecycle events split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun ChatViewModel.clearSelectedFile() = chatInputCoordinator.clearSelectedFile()

fun ChatViewModel.stopGeneration() {
    val currentUiState = uiState.value
    if (!currentUiState.isGenerating || !currentUiState.canStop) {
        loggingPort.debug(
            ChatViewModel.TAG,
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
        scope = vmScope,
        activeTurnKey = activeTurnKey,
        finalContent = finalContent,
    )
    toolExecutionBannerCoordinator.clearBanner()
}

fun ChatViewModel.onNavigationChatIdChanged(chatId: ChatId?) {
    inferenceOrchestrator.syncActiveChatFromNavigation(chatId)
}

fun ChatViewModel.createNewChat() {
    onStopTts()
    liveVoiceCoordinator.cancel()
    speechInputCoordinator.stopListening()
    activeTurnKeyFlow.value?.let { key ->
        vmScope.launch {
            clearActiveChatTurnSnapshot(key)
            inferenceOrchestrator.acknowledgeTurn(key)
        }
    }
    inferenceOrchestrator.createNewChat()
    chatInputCoordinator.clearInput()
    chatInputCoordinator.clearModelOverride()
    mutableModelOverrideSheetVisibleFlow().value = false
    vmScope.launch(start = CoroutineStart.UNDISPATCHED) {
        val persistedMode = getSelectedChatMode().first()
        chatInputCoordinator.onModeChange(ChatModeMapper.run { persistedMode.toUi() })
    }
    toolExecutionBannerCoordinator.clearBanner()
}

fun ChatViewModel.onSendMessage() {
    val input = chatInputCoordinator.inputText.value
    val fileText = chatInputCoordinator.selectedFileText.value
    val fileName = chatInputCoordinator.selectedFileName.value

    vmScope.launch(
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
            scope = vmScope,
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

private fun ChatUiState.activeTurnKeyFromIndicator(): ActiveChatTurnKey? {
    val chatId = chatId ?: return null
    val messageId = activeIndicatorMessageId ?: return null
    return messageId
        .takeIf { id ->
            messages.any { message -> message.id == id && message.role == MessageRole.Assistant }
        }?.let { id -> ActiveChatTurnKey(ChatId(chatId), MessageId(id)) }
}
