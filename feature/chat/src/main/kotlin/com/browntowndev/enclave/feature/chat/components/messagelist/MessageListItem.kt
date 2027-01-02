package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.GeneratingIndicator
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponse
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ThinkingDetailsBottomSheet
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorRowUi
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorSurface
import com.browntowndev.enclave.feature.chat.components.error.FailedTurnMessageStatus
import com.browntowndev.enclave.feature.chat.components.messagebubble.MessageBubble
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction
import com.browntowndev.enclave.feature.chat.mapping.endsWithActivityRun
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

// ENC-943 (LongMethod, 62 lines): Compose screen body: declarative layout in reading order.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongMethod")
@Composable
internal fun MessageListItem(
    messageListItemArgs: MessageListItemArgs,
    modifier: Modifier = Modifier,
) {
    val reserveCrewGeneratingSlotState =
        rememberReserveCrewGeneratingSlot(chatMode = messageListItemArgs.chatMode, message = messageListItemArgs.message)
    var reserveCrewGeneratingSlot by reserveCrewGeneratingSlotState

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
    ) {
        val (hasTranscriptSegments, hasRunningActivity, hasPhaseLiveHeader) =
            messageListTranscriptFlags(messageListItemArgs.message)
        if (!hasTranscriptSegments) {
            MessageListItemIndicators(
                messageListItemIndicatorsArgs = MessageListItemIndicatorsArgs(
                    modelDisplayName = messageListItemArgs.message.modelDisplayName,
                    indicatorState = messageListItemArgs.message.indicatorState,
                    transcriptSegments = messageListItemArgs.message.transcriptSegments,
                    chatMode = messageListItemArgs.chatMode,
                    placement = MessageListIndicatorPlacement.TopLevel,
                    reserveCrewGeneratingSlot = reserveCrewGeneratingSlot,
                    isPreview = messageListItemArgs.isPreview,
                ),
            )
        }

        if (messageListItemArgs.message.role == MessageRole.User) {
            MessageBubble(
                message = messageListItemArgs.message,
                onEditClick = messageListItemArgs.callbacks.onEditMessage,
            )
        } else {
            AssistantResponse(
                message = messageListItemArgs.message,
                isPreview = messageListItemArgs.isPreview,
                hasTtsProviderAssigned = messageListItemArgs.hasTtsProviderAssigned,
                isPlayingTts = messageListItemArgs.isPlayingTts,
                isLoadingTts = messageListItemArgs.isLoadingTts,
                isPausedTts = messageListItemArgs.isPausedTts,
                trailingStatusIndicator =
                    messageListTrailingIndicators(
                        messageListTrailingIndicatorsArgs = MessageListTrailingIndicatorsArgs(
                            message = messageListItemArgs.message,
                            hasTranscriptSegments = hasTranscriptSegments,
                            hasRunningActivity = hasRunningActivity,
                            hasPhaseLiveHeader = hasPhaseLiveHeader,
                            chatMode = messageListItemArgs.chatMode,
                            reserveCrewGeneratingSlotState = reserveCrewGeneratingSlotState,
                            isPreview = messageListItemArgs.isPreview,
                        ),
                    ),
                onPlayAudio = messageListItemArgs.callbacks.onPlayAudio,
                onPauseAudio = messageListItemArgs.callbacks.onPauseAudio,
                onArtifactCardClick = messageListItemArgs.callbacks.onArtifactCardClick,
                onNavigateToStudio = messageListItemArgs.callbacks.onNavigateToStudio,
                onShareClick = messageListItemArgs.callbacks.onShareClick,
                onStatsClick = messageListItemArgs.callbacks.onStatsClick,
                onCouncilSeatClick = messageListItemArgs.callbacks.onCouncilSeatClick,
            )
        }

        messageListItemArgs.turnError?.let { turnError ->
            MessageListTurnErrorBlock(
                turnError = turnError,
                callbacks = messageListItemArgs.callbacks,
            )
        }
    }
}

internal data class MessageListItemArgs(
    val message: ChatMessage,
    val hasTtsProviderAssigned: Boolean,
    val isPlayingTts: Boolean,
    val isLoadingTts: Boolean,
    val isPausedTts: Boolean,
    val chatMode: ChatModeUi,
    val callbacks: MessageListCallbacks,
    val isPreview: Boolean,
    val turnError: ChatTurnErrorRowUi? = null,
)

@Composable
private fun MessageListTurnErrorBlock(
    turnError: ChatTurnErrorRowUi,
    callbacks: MessageListCallbacks,
) {
    val onRetry =
        remember(turnError.noticeId, turnError.canRetry, callbacks) {
            if (turnError.canRetry) {
                { callbacks.onTurnErrorAction(turnError.noticeId, ChatTurnErrorAction.RETRY) }
            } else {
                null
            }
        }
    val onAction =
        remember(turnError.noticeId, callbacks) {
            { action: ChatTurnErrorAction -> callbacks.onTurnErrorAction(turnError.noticeId, action) }
        }
    val onDismiss =
        remember(turnError.noticeId, callbacks) {
            { callbacks.onTurnErrorDismiss(turnError.noticeId) }
        }
    FailedTurnMessageStatus(
        label = turnError.statusLabel,
        onRetry = onRetry,
        modifier = Modifier.padding(top = ShippopotamusSpacing.s4),
    )
    if (turnError.cardVisible) {
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        ChatTurnErrorSurface(
            error = turnError.error,
            onAction = onAction,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun rememberReserveCrewGeneratingSlot(
    chatMode: ChatModeUi,
    message: ChatMessage,
): androidx.compose.runtime.MutableState<Boolean> {
    val state = remember(message.id) { mutableStateOf(value = false) }
    // Synchronous one-way latch: SideEffect, not LaunchedEffect (ENC-1108).
    // The block never suspends, and re-running it on every composition is
    // harmless because the write is idempotent and never reverses.
    SideEffect {
        if ((chatMode == ChatModeUi.COUNCIL) && (message.indicatorState is IndicatorState.Generating)) {
            state.value = true
        }
    }
    return state
}

private fun messageListTranscriptFlags(message: ChatMessage): Triple<Boolean, Boolean, Boolean> {
    val hasTranscriptSegments = message.transcriptSegments.isNotEmpty()
    // Mirrors TurnActivitySummary.hasRunningActivity: a streaming thought or a running
    // tool wave is live in its run's collapsible header (ENC-1483), so it owns status UI
    // and the trailing strip stays hidden. A phase-live last run (Thinking indicator at
    // the transcript end, no streaming segment yet) owns the Thinking strip the same way.
    // With neither, no live header renders yet and the trailing strip fills the gap.
    val hasRunningActivity =
        message.transcriptSegments.any { segment ->
            when (segment) {
                is TranscriptSegmentUi.ThinkingBlock -> segment.isStreaming
                is TranscriptSegmentUi.ToolCallsRow -> segment.isRunning
                is TranscriptSegmentUi.AnswerBlock, is TranscriptSegmentUi.UserSteer -> false
            }
        }
    val hasPhaseLiveHeader =
        message.indicatorState is IndicatorState.Thinking && endsWithActivityRun(message.transcriptSegments)
    return Triple(hasTranscriptSegments, hasRunningActivity, hasPhaseLiveHeader)
}
