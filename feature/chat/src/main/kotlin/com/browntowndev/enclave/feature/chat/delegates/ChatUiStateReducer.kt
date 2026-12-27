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
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.ArtifactExportSheetState
import com.browntowndev.enclave.feature.chat.ChatMessageProjector
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ChatUiState
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.ShareState
import com.browntowndev.enclave.feature.chat.mapping.ChatMessageUiMapper
import com.browntowndev.enclave.feature.chat.mapping.PhotoAttachmentPolicy
import com.browntowndev.enclave.feature.chat.mapping.TurnPhaseIndicatorMapper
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
            val dictationNotices: SpeechNoticeState = SpeechNoticeState(),
            val hasLiveVoiceProviderAssigned: Boolean = false,
            val hapticState: HapticReducerState = HapticReducerState(),
            val selectedModelOverride: ChatModelOverride? = null,
        )

        data class ReduceResult(
            val uiState: ChatUiState,
            val hapticState: HapticReducerState,
            /** ENC-1073: failure notices newly detected by this reduction. */
            val newNotices: List<com.browntowndev.enclave.feature.chat.ChatNotice> = emptyList(),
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
            val reconciledMessages =
                reconcileGeneratedMediaUris(projectedMessages.messages, params.studioMediaMap)
            val tracked =
                trackIndicators(
                    messages = reconciledMessages,
                    phasesByMessage = projectedMessages.phasesByMessage,
                    modelDisplayNames = params.modelDisplayNames,
                )
            val chatMessages = tracked.chatMessages
            val scan = tracked.scan
            val hapticResolution =
                resolveResponseHapticPhase(
                    hapticState = params.hapticState,
                    visibleTextHapticSignature = chatMessages.latestVisibleTextHapticSignature(),
                    hasThinkingIndicator = scan.hasThinkingIndicator,
                )
            return ReduceResult(
                uiState = buildChatUiState(params, chatMessages, scan, tracked.screenActivity, hapticResolution),
                hapticState = hapticResolution.updatedState,
                newNotices = chatMessageProjector.drainNotices(),
            )
        }

        private fun trackIndicators(
            messages: List<Message>,
            phasesByMessage: Map<MessageId, TurnPhase?>,
            modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
        ): TrackedMessages {
            val chatMessages =
                messages.map { message ->
                    chatMessageUiMapper.map(message, modelDisplayNames, phasesByMessage[message.id])
                }
            // Screen activity derives from the one active message only
            // (ENC-1194 rows 13/17): completed council steps are
            // Terminal and never count. The latest Active assistant
            // message in transcript order is the active one.
            val activePhase =
                messages
                    .lastOrNull { message ->
                        message.role == Role.ASSISTANT &&
                            TurnPhaseIndicatorMapper.effectivePhase(phasesByMessage[message.id], message) is TurnPhase.Active
                    }?.let { message ->
                        TurnPhaseIndicatorMapper.effectivePhase(phasesByMessage[message.id], message)
                    }
            return TrackedMessages(
                chatMessages = chatMessages,
                scan = scanIndicators(chatMessages),
                screenActivity = TurnPhaseIndicatorMapper.screenActivityFor(activePhase),
            )
        }

    }
