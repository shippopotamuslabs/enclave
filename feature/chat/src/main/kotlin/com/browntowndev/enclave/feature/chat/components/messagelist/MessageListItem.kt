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
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.GeneratingIndicator
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponse
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ThinkingDetailsBottomSheet
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorRowUi
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorSurface
import com.browntowndev.enclave.feature.chat.components.error.FailedTurnMessageStatus
import com.browntowndev.enclave.feature.chat.components.messagebubble.MessageBubble
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

/** Reserved height for [GeneratingIndicator] so completion does not collapse layout and shift scroll. */
internal val CrewGeneratingIndicatorReservedHeight = 62.dp

internal sealed interface MessageListIndicatorPlacement {
    val suppressDuplicateThoughtForHeader: Boolean
    val hasTranscriptSegments: Boolean
    val hasStreamingThinkingSegment: Boolean

    data object TopLevel : MessageListIndicatorPlacement {
        override val suppressDuplicateThoughtForHeader: Boolean = false
        override val hasTranscriptSegments: Boolean = false
        override val hasStreamingThinkingSegment: Boolean = false
    }

    data class TranscriptTrailing(
        override val hasStreamingThinkingSegment: Boolean,
    ) : MessageListIndicatorPlacement {
        override val suppressDuplicateThoughtForHeader: Boolean = true
        override val hasTranscriptSegments: Boolean = true
    }
}

internal data class MessageListItemArgs(
    val message: ChatMessage,
    val activeToolCallBanner: ToolCallBannerUi?,
    val hasTtsProviderAssigned: Boolean,
    val isPlayingTts: Boolean,
    val isLoadingTts: Boolean,
    val isPausedTts: Boolean,
    val chatMode: ChatModeUi,
    val callbacks: MessageListCallbacks,
    val isPreview: Boolean,
    val turnError: ChatTurnErrorRowUi? = null,
)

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
        val (hasTranscriptSegments, hasStreamingThinkingSegment) = messageListTranscriptFlags(messageListItemArgs.message)
        if (!hasTranscriptSegments) {
            MessageListItemIndicators(
                messageListItemIndicatorsArgs = MessageListItemIndicatorsArgs(
                    modelDisplayName = messageListItemArgs.message.modelDisplayName,
                    indicatorState = messageListItemArgs.message.indicatorState,
                    transcriptSegments = messageListItemArgs.message.transcriptSegments,
                    activeToolCallBanner = messageListItemArgs.activeToolCallBanner,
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
                toolCallBanner = messageListItemArgs.activeToolCallBanner,
                trailingStatusIndicator =
                    messageListTrailingIndicators(
                        messageListTrailingIndicatorsArgs = MessageListTrailingIndicatorsArgs(
                            message = messageListItemArgs.message,
                            hasTranscriptSegments = hasTranscriptSegments,
                            hasStreamingThinkingSegment = hasStreamingThinkingSegment,
                            activeToolCallBanner = messageListItemArgs.activeToolCallBanner,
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

private fun messageListTranscriptFlags(message: ChatMessage): Pair<Boolean, Boolean> {
    val hasTranscriptSegments = message.transcriptSegments.isNotEmpty()
    val hasStreamingThinkingSegment =
        message.transcriptSegments.any { segment ->
            (segment is TranscriptSegmentUi.ThinkingBlock) && segment.isStreaming
        }
    return hasTranscriptSegments to hasStreamingThinkingSegment
}

private data class MessageListTrailingIndicatorsArgs(
    val message: ChatMessage,
    val hasTranscriptSegments: Boolean,
    val hasStreamingThinkingSegment: Boolean,
    val activeToolCallBanner: ToolCallBannerUi?,
    val chatMode: ChatModeUi,
    val reserveCrewGeneratingSlotState: androidx.compose.runtime.State<Boolean>,
    val isPreview: Boolean,
)

private fun messageListTrailingIndicators(
    messageListTrailingIndicatorsArgs: MessageListTrailingIndicatorsArgs,
): (@Composable () -> Unit)? {
    return if (messageListTrailingIndicatorsArgs.hasTranscriptSegments) {
        {
            MessageListItemIndicators(
                messageListItemIndicatorsArgs = MessageListItemIndicatorsArgs(
                    modelDisplayName = messageListTrailingIndicatorsArgs.message.modelDisplayName,
                    indicatorState = messageListTrailingIndicatorsArgs.message.indicatorState,
                    transcriptSegments = messageListTrailingIndicatorsArgs.message.transcriptSegments,
                    activeToolCallBanner = messageListTrailingIndicatorsArgs.activeToolCallBanner,
                    chatMode = messageListTrailingIndicatorsArgs.chatMode,
                    placement = MessageListIndicatorPlacement.TranscriptTrailing(
                        hasStreamingThinkingSegment = messageListTrailingIndicatorsArgs.hasStreamingThinkingSegment,
                    ),
                    reserveCrewGeneratingSlot = messageListTrailingIndicatorsArgs.reserveCrewGeneratingSlotState.value,
                    isPreview = messageListTrailingIndicatorsArgs.isPreview,
                ),
            )
        }
    } else {
        null
    }
}

private data class MessageListItemIndicatorsArgs(
    val modelDisplayName: String,
    val indicatorState: IndicatorState?,
    val transcriptSegments: List<TranscriptSegmentUi>,
    val activeToolCallBanner: ToolCallBannerUi?,
    val chatMode: ChatModeUi,
    val placement: MessageListIndicatorPlacement,
    val reserveCrewGeneratingSlot: Boolean,
    val isPreview: Boolean,
)

@Composable
private fun MessageListItemIndicators(
    messageListItemIndicatorsArgs: MessageListItemIndicatorsArgs,
) {
    if ((messageListItemIndicatorsArgs.indicatorState == null) && (messageListItemIndicatorsArgs.activeToolCallBanner == null)) return

    var isThinkingSheetVisible by remember { mutableStateOf(value = false) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }

    val startTime = messageListItemIndicatorsArgs.indicatorState?.let(::indicatorThinkingStartTime) ?: 0L
    val isThinkingActive = messageListItemIndicatorsArgs.indicatorState?.let(::isIndicatorThinkingActive) ?: false

    if ((startTime > 0) && isThinkingActive) {
        LaunchedEffect(startTime) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - startTime) / 1000).toInt()
                delay(1.seconds)
            }
        }
    }

    LaunchedEffect(messageListItemIndicatorsArgs.indicatorState) {
        if ((messageListItemIndicatorsArgs.indicatorState != null) && !isThinkingActive) {
            elapsedSeconds = settledIndicatorElapsedSeconds(messageListItemIndicatorsArgs.indicatorState)
        }
    }

    MessageListIndicatorBody(
        messageListIndicatorBodyArgs = MessageListIndicatorBodyArgs(
            modelDisplayName = messageListItemIndicatorsArgs.modelDisplayName,
            indicatorState = messageListItemIndicatorsArgs.indicatorState,
            activeToolCallBanner = messageListItemIndicatorsArgs.activeToolCallBanner,
            chatMode = messageListItemIndicatorsArgs.chatMode,
            placement = messageListItemIndicatorsArgs.placement,
            reserveCrewGeneratingSlot = messageListItemIndicatorsArgs.reserveCrewGeneratingSlot,
            elapsedSeconds = elapsedSeconds,
            isThinkingSheetVisible = isThinkingSheetVisible,
        ),
    ) {
        isThinkingSheetVisible = !isThinkingSheetVisible
    }

    if (isThinkingSheetVisible && (messageListItemIndicatorsArgs.indicatorState != null)) {
        ThinkingDetailsBottomSheet(
            isVisible = true,
            thinkingRaw =
                liveThinkingTextForSheet(messageListItemIndicatorsArgs.transcriptSegments, messageListItemIndicatorsArgs.indicatorState),
            thinkingDurationSeconds = indicatorThinkingDurationForSheet(messageListItemIndicatorsArgs.indicatorState),
            elapsedSeconds = elapsedSeconds,
            isStreaming = isIndicatorStreaming(messageListItemIndicatorsArgs.indicatorState),
            onDismiss = { isThinkingSheetVisible = false },
            isPreview = messageListItemIndicatorsArgs.isPreview,
        )
    }
}

internal data class MessageListIndicatorBodyArgs(
    val modelDisplayName: String,
    val indicatorState: IndicatorState?,
    val activeToolCallBanner: ToolCallBannerUi?,
    val chatMode: ChatModeUi,
    val placement: MessageListIndicatorPlacement,
    val reserveCrewGeneratingSlot: Boolean,
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
)
