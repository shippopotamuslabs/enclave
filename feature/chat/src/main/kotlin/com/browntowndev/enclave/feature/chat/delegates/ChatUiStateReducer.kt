package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.ArtifactExportSheetState
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatMessageProjector
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ChatUiState
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.ResponseHapticPhase
import com.browntowndev.enclave.feature.chat.ShareState
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper
import com.browntowndev.enclave.feature.chat.mapping.ChatMessageUiMapper
import com.browntowndev.enclave.feature.chat.mapping.PhotoAttachmentPolicy
import com.browntowndev.enclave.feature.chat.toChatSpeechStateUi
import javax.inject.Inject

/** Pure presentation reducer (ENC-525 classification): maps session/input flows to UiState with no port access. */
class ChatUiStateReducer
    @Inject
    constructor(
        private val chatMessageUiMapper: ChatMessageUiMapper,
    ) {
        private val chatMessageProjector = ChatMessageProjector()

        data class HapticReducerState(
            val lastResponseHapticMessageId: String? = null,
            val lastResponseHapticVisibleTextLength: Int = 0,
            val responseHapticPulseKey: Long = 0L,
        )

        data class ReduceParams(
            val settings: SettingsData,
            val inputText: String,
            val selectedMode: ChatModeUi,
            val selectedImageUris: List<String>,
            val selectedFileName: String?,
            val speechState: SpeechState,
            val attachmentPolicy: PhotoAttachmentPolicy,
            val isGlobalInferenceBlocked: Boolean,
            val dbMessages: List<Message>,
            val activeTurnKey: ActiveChatTurnKey?,
            val activeTurnSnapshot: AccumulatedMessages?,
            val activeToolCallBanner: ToolCallBannerUi?,
            val hasTtsProviderAssigned: Boolean,
            val isPlayingTts: Boolean,
            val isLoadingTts: Boolean = false,
            val isPausedTts: Boolean = false,
            val studioMediaMap: Map<String, StudioMediaAsset>,
            val shareState: ShareState,
            val isReadOnly: Boolean,
            val sharedMessages: List<Message>,
            val artifactExportSheet: ArtifactExportSheetState,
            val chatId: ChatId?,
            val modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
            val hasConfiguredChatModel: Boolean = true,
            val liveVoiceState: LiveVoiceUiState = LiveVoiceUiState.Idle,
            val canUndoDictationCleanup: Boolean = false,
            val hasLiveVoiceProviderAssigned: Boolean = false,
            val hapticState: HapticReducerState = HapticReducerState(),
            val selectedModelOverride: ChatModelOverride? = null,
        )

        data class ReduceResult(
            val uiState: ChatUiState,
            val acknowledgedTurnKey: ActiveChatTurnKey?,
            val hapticState: HapticReducerState,
        )

        fun reduce(params: ReduceParams): ReduceResult {
            chatMessageUiMapper.onActiveChatChanged(params.chatId)
            chatMessageProjector.onActiveChatChanged(params.chatId)
            val messages = if (params.isReadOnly) params.sharedMessages else params.dbMessages
            val projectedMessages =
                chatMessageProjector.project(
                    dbMessages = messages,
                    activeSnapshot = params.activeTurnSnapshot,
                    activeKey = params.activeTurnKey,
                )
            val acknowledgedTurnKey = params.activeTurnKey.takeIf { projectedMessages.handoffReady }
            val reconciledMessages =
                reconcileGeneratedMediaUris(projectedMessages.messages, params.studioMediaMap)
            val tracked = trackIndicators(reconciledMessages, params.modelDisplayNames)
            val chatMessages = tracked.chatMessages
            val tracking = tracked.tracking
            applyActiveToolCallBanner(params, chatMessages, tracking)
            val hapticResolution =
                resolveResponseHapticPhase(
                    hapticState = params.hapticState,
                    activeToolCallBanner = params.activeToolCallBanner,
                    visibleTextHapticSignature = chatMessages.latestVisibleTextHapticSignature(),
                    hasThinkingIndicator = tracking.hasThinkingIndicator,
                )
            return ReduceResult(
                uiState = buildChatUiState(params, chatMessages, tracking, hapticResolution),
                acknowledgedTurnKey = acknowledgedTurnKey,
                hapticState = hapticResolution.updatedState,
            )
        }

        private data class IndicatorTracking(
            var isGenerating: Boolean = false,
            var canStop: Boolean = true,
            var hasActiveIndicator: Boolean = false,
            var activeIndicatorMessageId: String? = null,
            var hasThinkingIndicator: Boolean = false,
        )

        private data class TrackedMessages(
            val chatMessages: List<ChatMessage>,
            val tracking: IndicatorTracking,
        )

        private fun reconcileGeneratedMediaUris(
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

        private fun trackIndicators(
            messages: List<Message>,
            modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
        ): TrackedMessages {
            val tracking = IndicatorTracking()
            val chatMessages =
                messages.map { message ->
                    val chatMessage = chatMessageUiMapper.map(message, modelDisplayNames)
                    observeIndicator(chatMessage, tracking)
                    chatMessage
                }
            return TrackedMessages(chatMessages = chatMessages, tracking = tracking)
        }

        private fun observeIndicator(
            chatMessage: ChatMessage,
            tracking: IndicatorTracking,
        ) {
            val state = chatMessage.indicatorState
            if (state == null || state is IndicatorState.None) return
            tracking.hasActiveIndicator = true
            tracking.activeIndicatorMessageId = chatMessage.id
            if (!tracking.isGenerating && state.isActiveGenerationState()) {
                tracking.isGenerating = true
                if (state is IndicatorState.EngineLoading) {
                    tracking.canStop = false
                }
            }
            if (state is IndicatorState.Thinking && chatMessage.visibleAnswerTextLength() == 0) {
                tracking.hasThinkingIndicator = true
            }
        }

        private fun IndicatorState.isActiveGenerationState(): Boolean =
            this is IndicatorState.Generating ||
                this is IndicatorState.Thinking ||
                this is IndicatorState.Processing ||
                this is IndicatorState.EngineLoading

        private fun applyActiveToolCallBanner(
            params: ReduceParams,
            chatMessages: List<ChatMessage>,
            tracking: IndicatorTracking,
        ) {
            if (params.activeToolCallBanner == null) return
            tracking.hasActiveIndicator = true
            tracking.isGenerating = true
            tracking.activeIndicatorMessageId =
                resolveActiveToolCallMessageId(
                    activeIndicatorMessageId = tracking.activeIndicatorMessageId,
                    activeTurnKey = params.activeTurnKey,
                    chatMessages = chatMessages,
                )
        }

        private fun buildChatUiState(
            params: ReduceParams,
            chatMessages: List<ChatMessage>,
            tracking: IndicatorTracking,
            hapticResolution: HapticResolution,
        ): ChatUiState =
            ChatUiState(
                messages = chatMessages,
                inputText = params.inputText,
                speechState = params.speechState.toChatSpeechStateUi(),
                canUndoDictationCleanup = params.canUndoDictationCleanup,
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
                isGenerating = tracking.isGenerating,
                canStop = tracking.canStop,
                hasActiveIndicator = tracking.hasActiveIndicator,
                activeIndicatorMessageId = tracking.activeIndicatorMessageId,
                activeToolCallBanner = params.activeToolCallBanner,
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

        private fun resolveActiveToolCallMessageId(
            activeIndicatorMessageId: String?,
            activeTurnKey: ActiveChatTurnKey?,
            chatMessages: List<ChatMessage>,
        ): String? =
            activeIndicatorMessageId
                ?: activeTurnKey
                    ?.assistantMessageId
                    ?.takeIf { assistantMessageId -> chatMessages.any { it.id == assistantMessageId.value } }
                    ?.let { it.value }
                ?: chatMessages.lastOrNull { it.role == MessageRole.Assistant }?.id
                ?: chatMessages.lastOrNull { it.role == MessageRole.User }?.id

        private data class HapticResolution(
            val phase: ResponseHapticPhase,
            val updatedState: HapticReducerState,
        )

        private fun resolveResponseHapticPhase(
            hapticState: HapticReducerState,
            activeToolCallBanner: ToolCallBannerUi?,
            visibleTextHapticSignature: ResponseHapticSignature?,
            hasThinkingIndicator: Boolean,
        ): HapticResolution {
            if (activeToolCallBanner != null) {
                return HapticResolution(
                    phase = ResponseHapticPhase.None,
                    updatedState =
                        hapticState.copy(
                            lastResponseHapticMessageId = visibleTextHapticSignature?.messageId,
                            lastResponseHapticVisibleTextLength = visibleTextHapticSignature?.visibleTextLength ?: 0,
                        ),
                )
            }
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

        private fun List<ChatMessage>.latestVisibleTextHapticSignature(): ResponseHapticSignature? =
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

        private fun resolveModelNameForMode(
            mode: ChatModeUi,
            modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
            selectedModelOverride: ChatModelOverride?,
        ): String? {
            val modelType =
                when (mode) {
                    ChatModeUi.FAST -> ModelType.FAST
                    ChatModeUi.THINKING -> ModelType.THINKING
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

        private fun ChatMessage.visibleAnswerTextLength(): Int {
            val answerTextLength =
                transcriptSegments
                    .filterIsInstance<TranscriptSegmentUi.AnswerBlock>()
                    .sumOf { segment -> segment.text.length }
            return answerTextLength.takeIf { it > 0 } ?: content.text.length
        }

        private data class ResponseHapticSignature(
            val messageId: String,
            val visibleTextLength: Int,
        )
    }
