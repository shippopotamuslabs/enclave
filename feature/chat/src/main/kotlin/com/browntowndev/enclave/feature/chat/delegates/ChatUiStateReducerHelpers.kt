package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ChatUiState
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.ResponseHapticPhase
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper
import com.browntowndev.enclave.feature.chat.mapping.TurnPhaseIndicatorMapper
import com.browntowndev.enclave.feature.chat.toChatSpeechStateUi

/**
 * Indicator presence scan over mapped messages (ENC-1194 slice F):
 * empty-state and haptic inputs only. Generating/stop activity no
 * longer derives here; it comes from the one active message's phase
 * through [TurnPhaseIndicatorMapper.screenActivityFor].
 */
internal data class IndicatorScan(
    val hasActiveIndicator: Boolean = false,
    val activeIndicatorMessageId: String? = null,
    val hasThinkingIndicator: Boolean = false,
)

internal data class TrackedMessages(
    val chatMessages: List<ChatMessage>,
    val scan: IndicatorScan,
    val screenActivity: TurnPhaseIndicatorMapper.ScreenActivity,
)

internal fun reconcileGeneratedMediaUris(
    messages: List<Message>,
    studioMediaMap: Map<String, StudioMediaAsset>,
): List<Message> =
    messages.map { message ->
        if (message.content.generatedMediaAssetIds.isEmpty()) {
            message
        } else {
            val reconciledUris =
                message.content.generatedMediaAssetIds.mapIndexed { index, id ->
                    studioMediaMap[id]?.localUri
                        ?: message.content.generatedMediaUris.getOrNull(index)
                        ?: ""
                }
            message.copy(
                content = message.content.copy(generatedMediaUris = reconciledUris),
            )
        }
    }

internal fun scanIndicators(chatMessages: List<ChatMessage>): IndicatorScan {
    var hasActiveIndicator = false
    var activeIndicatorMessageId: String? = null
    var hasThinkingIndicator = false
    chatMessages.forEach { chatMessage ->
        val state = chatMessage.indicatorState
        if (state == null || state is IndicatorState.None) return@forEach
        hasActiveIndicator = true
        activeIndicatorMessageId = chatMessage.id
        if (state is IndicatorState.Thinking && chatMessage.visibleAnswerTextLength() == 0) {
            hasThinkingIndicator = true
        }
    }
    return IndicatorScan(
        hasActiveIndicator = hasActiveIndicator,
        activeIndicatorMessageId = activeIndicatorMessageId,
        hasThinkingIndicator = hasThinkingIndicator,
    )
}

internal fun buildChatUiState(
    params: ChatUiStateReducer.ReduceParams,
    chatMessages: List<ChatMessage>,
    scan: IndicatorScan,
    screenActivity: TurnPhaseIndicatorMapper.ScreenActivity,
    hapticResolution: HapticResolution,
): ChatUiState =
    ChatUiState(
        messages = chatMessages,
        inputText = params.inputText,
        speechState = params.speechState.toChatSpeechStateUi(),
        dictationNotices = params.dictationNotices,
        selectedImageUris = params.selectedImageUris,
        selectedFileName = params.selectedFileName,
        isPhotoAttachmentEnabled = params.attachmentPolicy.isEnabled,
        photoAttachmentMaxItems = params.attachmentPolicy.maxItems,
        photoAttachmentDisabledReason = params.attachmentPolicy.disabledReason,
        selectedMode = params.selectedMode,
        selectedModeModelName =
            resolveModelNameForMode(
                mode = params.selectedMode,
                modelDisplayNames = params.modelDisplayNames,
                selectedModelOverride = params.selectedModelOverride,
            ),
        selectedModeSource =
            resolveSourceForMode(
                mode = params.selectedMode,
                modelDisplayNames = params.modelDisplayNames,
                selectedModelOverride = params.selectedModelOverride,
            ),
        modeModelNames =
            ChatModeUi.entries
                .filter { it != ChatModeUi.OTHER }
                .associateWith { mode ->
                    resolveModelNameForMode(
                        mode = mode,
                        modelDisplayNames = params.modelDisplayNames,
                        selectedModelOverride = null,
                    )
                },
        isChatModelConfigured = params.hasConfiguredChatModel || params.selectedModelOverride != null,
        isGlobalInferenceBlocked = params.isGlobalInferenceBlocked,
        hapticResponse = params.settings.hapticResponse,
        responseHapticPhase = hapticResolution.phase,
        responseHapticPulseKey = hapticResolution.updatedState.responseHapticPulseKey,
        chatId = params.chatId?.value,
        isGenerating = screenActivity.isGenerating,
        canStop = screenActivity.canStop,
        hasActiveIndicator = scan.hasActiveIndicator,
        activeIndicatorMessageId = scan.activeIndicatorMessageId,
        backgroundInferenceEnabled = params.settings.backgroundInferenceEnabled,
        hasTtsProviderAssigned = params.hasTtsProviderAssigned,
        liveVoiceState = params.liveVoiceState,
        hasLiveVoiceProviderAssigned = params.hasLiveVoiceProviderAssigned,
        isPlayingTts = params.isPlayingTts,
        isLoadingTts = params.isLoadingTts,
        isPausedTts = params.isPausedTts,
        shareState = params.shareState,
        isReadOnly = params.isReadOnly,
        artifactExportSheet = params.artifactExportSheet,
    )


internal data class HapticResolution(
    val phase: ResponseHapticPhase,
    val updatedState: ChatUiStateReducer.HapticReducerState,
)

internal fun resolveResponseHapticPhase(
    hapticState: ChatUiStateReducer.HapticReducerState,
    visibleTextHapticSignature: ResponseHapticSignature?,
    hasThinkingIndicator: Boolean,
): HapticResolution {
    if (visibleTextHapticSignature == null) {
        return HapticResolution(
            phase =
                if (hasThinkingIndicator) {
                    ResponseHapticPhase.ThinkingPulse
                } else {
                    ResponseHapticPhase.None
                },
            updatedState =
                hapticState.copy(
                    lastResponseHapticMessageId = null,
                    lastResponseHapticVisibleTextLength = 0,
                ),
        )
    }

    val previousMessageId = hapticState.lastResponseHapticMessageId
    val previousVisibleTextLength = hapticState.lastResponseHapticVisibleTextLength
    val visibleTextAdvanced =
        previousMessageId != null &&
            previousMessageId == visibleTextHapticSignature.messageId &&
            visibleTextHapticSignature.visibleTextLength > previousVisibleTextLength
    val updatedState =
        hapticState.copy(
            lastResponseHapticMessageId = visibleTextHapticSignature.messageId,
            lastResponseHapticVisibleTextLength = visibleTextHapticSignature.visibleTextLength,
        )
    if (!visibleTextAdvanced) {
        return HapticResolution(
            phase = ResponseHapticPhase.None,
            updatedState = updatedState,
        )
    }

    return HapticResolution(
        phase = ResponseHapticPhase.GeneratingBuzz,
        updatedState =
            updatedState.copy(
                responseHapticPulseKey = updatedState.responseHapticPulseKey + 1,
            ),
    )
}

internal fun List<ChatMessage>.latestVisibleTextHapticSignature(): ResponseHapticSignature? =
    lastOrNull { message ->
        message.role == MessageRole.Assistant &&
            message.indicatorState is IndicatorState.Generating &&
            message.visibleAnswerTextLength() > 0
    }?.let { message ->
        ResponseHapticSignature(
            messageId = message.id,
            visibleTextLength = message.visibleAnswerTextLength(),
        )
    }

internal fun resolveModelNameForMode(
    mode: ChatModeUi,
    modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
    selectedModelOverride: ChatModelOverride?,
): String? {
    val modelType =
        when (mode) {
            // ENC-654: both slot chips show the DEFAULT slot's model name.
            ChatModeUi.FAST, ChatModeUi.THINKING -> ModelType.DEFAULT
            // Council fans out to up to 4 models; there is no single name to show.
            ChatModeUi.COUNCIL -> return null
            ChatModeUi.OTHER -> return selectedModelOverride?.displayName
        }
    return when (val result = modelDisplayNames[modelType]) {
        null -> null
        is ModelDisplayNameResult.Resolved -> result.name.takeIf { it.isNotEmpty() }
        ModelDisplayNameResult.DecryptFailed ->
            ChatInferenceErrorCopyMapper.MODEL_SETTINGS_DECRYPT_MESSAGE
    }
}

internal fun ChatMessage.visibleAnswerTextLength(): Int {
    val answerTextLength =
        transcriptSegments
            .filterIsInstance<TranscriptSegmentUi.AnswerBlock>()
            .sumOf { segment -> segment.text.length }
    return answerTextLength.takeIf { it > 0 } ?: content.text.length
}

internal data class ResponseHapticSignature(
    val messageId: String,
    val visibleTextLength: Int,
)
