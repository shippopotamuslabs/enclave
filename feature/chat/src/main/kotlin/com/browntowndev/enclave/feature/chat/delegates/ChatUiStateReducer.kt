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
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.ChatMessageProjector
import com.browntowndev.enclave.feature.chat.ProjectedMessage
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ChatUiState
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.ShareState
import com.browntowndev.enclave.feature.chat.mapping.ChatMessageUiMapper
import com.browntowndev.enclave.feature.chat.mapping.PhotoAttachmentPolicy
import com.browntowndev.enclave.feature.chat.mapping.TurnPhaseIndicatorMapper
import javax.inject.Inject

/**
 * Presentation reducer (ENC-525 classification): maps session/input flows
 * to UiState with no port access. Stateful helpers thread through
 * [ReduceParams]/[ReduceResult] instead of hidden instance state: the
 * haptic state and the media-reconcile memo below. Callers must confine
 * [reduce] calls to a single thread (the `@ChatReducerDispatcher`
 * dispatcher); the memo keys on referential equality and is not
 * synchronized.
 */
class ChatUiStateReducer
    @Inject
    constructor(
        private val chatMessageUiMapper: ChatMessageUiMapper,
    ) {
        private val chatMessageProjector = ChatMessageProjector()

        /**
         * One-entry memo for media-URI reconcile, keyed on referential
         * equality of the message list and the studio media map. Threaded
         * through params/result like [HapticReducerState] so the three
         * fields cannot desync between calls.
         */
        class MediaReconcileMemo {
            var lastMessages: List<Message>? = null
            var lastStudioMediaMap: Map<String, StudioMediaAsset>? = null
            var result: List<Message>? = null
        }

        data class HapticReducerState(
            val lastResponseHapticMessageId: String? = null,
            val lastResponseHapticVisibleTextLength: Int = 0,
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
            val chatId: ChatId?,
            val modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
            val hasConfiguredChatModel: Boolean = true,
            val liveVoiceState: LiveVoiceUiState = LiveVoiceUiState.Idle,
            val dictationNotices: SpeechNoticeState = SpeechNoticeState(),
            val hasLiveVoiceProviderAssigned: Boolean = false,
            val hapticState: HapticReducerState = HapticReducerState(),
            val mediaReconcileMemo: MediaReconcileMemo = MediaReconcileMemo(),
            val selectedModelOverride: ChatModelOverride? = null,
        )

        data class ReduceResult(
            val uiState: ChatUiState,
            val hapticState: HapticReducerState,
            val mediaReconcileMemo: MediaReconcileMemo,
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
                reconciledMediaUris(projectedMessages.messages, params.studioMediaMap, params.mediaReconcileMemo)
            val rows =
                projectedMessages.rows.zip(reconciledMessages) { row, message ->
                    ProjectedMessage(message, row.turnPhase)
                }
            val tracked =
                trackIndicators(
                    rows = rows,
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
                mediaReconcileMemo = params.mediaReconcileMemo,
                newNotices = chatMessageProjector.drainNotices(),
            )
        }

        private fun reconciledMediaUris(
            messages: List<Message>,
            studioMediaMap: Map<String, StudioMediaAsset>,
            memo: MediaReconcileMemo,
        ): List<Message> {
            if (messages === memo.lastMessages && studioMediaMap === memo.lastStudioMediaMap) {
                return memo.result ?: messages
            }
            val reconciled = reconcileGeneratedMediaUris(messages, studioMediaMap)
            memo.lastMessages = messages
            memo.lastStudioMediaMap = studioMediaMap
            memo.result = reconciled
            return reconciled
        }

        private fun trackIndicators(
            rows: List<ProjectedMessage>,
            modelDisplayNames: Map<ModelType, ModelDisplayNameResult>,
        ): TrackedMessages {
            // Resolve each row's phase once. The latest Active assistant
            // row drives screen activity; terminal rows never count.
            var activePhase: TurnPhase? = null
            val chatMessages =
                rows.map { row ->
                    val effective = TurnPhaseIndicatorMapper.effectivePhase(row.turnPhase, row.message)
                    if (row.message.role == Role.ASSISTANT && effective is TurnPhase.Active) {
                        activePhase = effective
                    }
                    chatMessageUiMapper.mapResolved(row.message, modelDisplayNames, effective)
                }
            return TrackedMessages(
                chatMessages = chatMessages,
                scan = scanIndicators(chatMessages),
                screenActivity = TurnPhaseIndicatorMapper.screenActivityFor(activePhase),
            )
        }

    }
