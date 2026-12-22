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
 * Input and mode events split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun ChatViewModel.onInputChange(inputText: String) {
    speechInputCoordinator.onInputChanged(inputText)
    chatInputCoordinator.onInputChange(inputText)
}

/** ENC-1157: revert a dictation cleanup back to the raw transcript in one tap. */
fun ChatViewModel.onUndoDictationCleanup() {
    speechInputCoordinator.undoCleanup()?.let { rawText ->
        chatInputCoordinator.onInputChange(rawText)
    }
}

fun ChatViewModel.onEditMessage(message: String) {
    speechInputCoordinator.onInputChanged(message)
    chatInputCoordinator.onInputChange(message)
}

fun ChatViewModel.onModeChange(mode: ChatModeUi) {
    chatInputCoordinator.onModeChange(mode)
    vmScope.launch(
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
        vmScope.launch {
            setSelectedChatMode(ChatModeMapper.run { mode.toDomain() })
        }
    }
}

fun ChatViewModel.onModelOverrideSelected(
    selection: com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
) {
    val sheetAssets = modelOverrideSheetAssetsStateFlow().value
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
    mutableModelOverrideSheetVisibleFlow().value = false
}

fun ChatViewModel.onImagesSelected(uris: List<String>) {
    vmScope.launch(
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
            scope = vmScope,
            maxItems = policy.maxItems,
            append = true,
        )
    }
}

fun ChatViewModel.removeImage(uri: String) = chatInputCoordinator.removeImage(uri)

fun ChatViewModel.clearSelectedImages() = chatInputCoordinator.clearSelectedImages()

fun ChatViewModel.onFileSelected(uri: String?) = chatInputCoordinator.onFileSelected(uri, vmScope)
