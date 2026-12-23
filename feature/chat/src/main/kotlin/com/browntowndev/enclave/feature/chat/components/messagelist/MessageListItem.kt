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
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.EngineLoadingIndicator
import com.browntowndev.enclave.feature.chat.components.GeneratingIndicator
import com.browntowndev.enclave.feature.chat.components.ProcessingIndicator
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponse
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ThinkingDetailsBottomSheet
import com.browntowndev.enclave.feature.chat.components.messagebubble.MessageBubble
import com.browntowndev.enclave.feature.chat.components.thinkingindicator.ThinkingIndicator
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

/** Reserved height for [GeneratingIndicator] so completion does not collapse layout and shift scroll. */
private val CrewGeneratingIndicatorReservedHeight = 62.dp

private sealed interface MessageListIndicatorPlacement {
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
)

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
            )
        }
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

private data class MessageListIndicatorBodyArgs(
    val modelDisplayName: String,
    val indicatorState: IndicatorState?,
    val activeToolCallBanner: ToolCallBannerUi?,
    val chatMode: ChatModeUi,
    val placement: MessageListIndicatorPlacement,
    val reserveCrewGeneratingSlot: Boolean,
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
)

@Composable
private fun MessageListIndicatorBody(
    messageListIndicatorBodyArgs: MessageListIndicatorBodyArgs,
    onToggleThinkingSheet: () -> Unit,
) {
    if (messageListIndicatorBodyArgs.activeToolCallBanner != null) {
        if (!shouldShowActiveToolCallBanner(messageListIndicatorBodyArgs.placement)) {
            return
        }
        ActiveToolCallIndicator(
            indicatorState = messageListIndicatorBodyArgs.indicatorState,
            activeToolCallBanner = messageListIndicatorBodyArgs.activeToolCallBanner,
            elapsedSeconds = messageListIndicatorBodyArgs.elapsedSeconds,
            isThinkingSheetVisible = messageListIndicatorBodyArgs.isThinkingSheetVisible,
            onToggleThinkingSheet = onToggleThinkingSheet,
        )
        return
    }

    when (messageListIndicatorBodyArgs.indicatorState) {
        is IndicatorState.EngineLoading ->
            EngineLoadingIndicatorSection(
                indicatorState = messageListIndicatorBodyArgs.indicatorState,
                placement = messageListIndicatorBodyArgs.placement,
                hasTranscriptSegments = messageListIndicatorBodyArgs.placement.hasTranscriptSegments,
                modelDisplayName = messageListIndicatorBodyArgs.modelDisplayName,
            )
        is IndicatorState.Thinking ->
            ThinkingIndicatorSection(
                thinkingIndicatorSectionArgs = ThinkingIndicatorSectionArgs(
                    indicatorState = messageListIndicatorBodyArgs.indicatorState,
                    placement = messageListIndicatorBodyArgs.placement,
                    suppressDuplicateThoughtForHeader = messageListIndicatorBodyArgs.placement.suppressDuplicateThoughtForHeader,
                    hasStreamingThinkingSegment = messageListIndicatorBodyArgs.placement.hasStreamingThinkingSegment,
                    elapsedSeconds = messageListIndicatorBodyArgs.elapsedSeconds,
                    isThinkingSheetVisible = messageListIndicatorBodyArgs.isThinkingSheetVisible,
                    onToggleThinkingSheet = onToggleThinkingSheet,
                ),
            )
        is IndicatorState.Processing ->
            ProcessingIndicatorSection(
                indicatorState = messageListIndicatorBodyArgs.indicatorState,
                placement = messageListIndicatorBodyArgs.placement,
                hasTranscriptSegments = messageListIndicatorBodyArgs.placement.hasTranscriptSegments,
                hasStreamingThinkingSegment = messageListIndicatorBodyArgs.placement.hasStreamingThinkingSegment,
            )
        is IndicatorState.Generating, is IndicatorState.Complete -> {
            IndicatorTopLevelSection(
                indicatorState = messageListIndicatorBodyArgs.indicatorState,
                placement = messageListIndicatorBodyArgs.placement,
                chatMode = messageListIndicatorBodyArgs.chatMode,
                reserveCrewGeneratingSlot = messageListIndicatorBodyArgs.reserveCrewGeneratingSlot,
                displayState =
                    ThinkingDisplayState(
                        elapsedSeconds = messageListIndicatorBodyArgs.elapsedSeconds,
                        isThinkingSheetVisible = messageListIndicatorBodyArgs.isThinkingSheetVisible,
                        onToggleThinkingSheet = onToggleThinkingSheet,
                    ),
            )
        }
        is IndicatorState.None, null -> Unit
    }
}

private fun shouldShowActiveToolCallBanner(placement: MessageListIndicatorPlacement): Boolean =
    !((placement is MessageListIndicatorPlacement.TranscriptTrailing) &&
        !showsTrailingActiveToolCall(placement.hasStreamingThinkingSegment))

private data class ThinkingDisplayState(
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
    val onToggleThinkingSheet: () -> Unit,
)

@Composable
private fun IndicatorTopLevelSection(
    indicatorState: IndicatorState,
    placement: MessageListIndicatorPlacement,
    chatMode: ChatModeUi,
    reserveCrewGeneratingSlot: Boolean,
    displayState: ThinkingDisplayState,
) {
    if (placement != MessageListIndicatorPlacement.TopLevel) return
    when (indicatorState) {
        is IndicatorState.Generating ->
            GeneratingIndicatorSection(
                generatingIndicatorSectionArgs = GeneratingIndicatorSectionArgs(
                    indicatorState = indicatorState,
                    chatMode = chatMode,
                    suppressDuplicateThoughtForHeader = placement.suppressDuplicateThoughtForHeader,
                    elapsedSeconds = displayState.elapsedSeconds,
                    isThinkingSheetVisible = displayState.isThinkingSheetVisible,
                    onToggleThinkingSheet = displayState.onToggleThinkingSheet,
                ),
            )
        is IndicatorState.Complete ->
            CompleteIndicatorSection(
                completeIndicatorSectionArgs = CompleteIndicatorSectionArgs(
                    indicatorState = indicatorState,
                    suppressDuplicateThoughtForHeader = placement.suppressDuplicateThoughtForHeader,
                    reserveCrewGeneratingSlot = reserveCrewGeneratingSlot,
                    elapsedSeconds = displayState.elapsedSeconds,
                    isThinkingSheetVisible = displayState.isThinkingSheetVisible,
                    onToggleThinkingSheet = displayState.onToggleThinkingSheet,
                ),
            )
        else -> Unit
    }
}

@Composable
private fun EngineLoadingIndicatorSection(
    indicatorState: IndicatorState.EngineLoading,
    placement: MessageListIndicatorPlacement,
    hasTranscriptSegments: Boolean,
    modelDisplayName: String,
) {
    if (
        (placement == MessageListIndicatorPlacement.TopLevel) &&
        messageListShowsTopLevelStatusIndicator(indicatorState, hasTranscriptSegments)
    ) {
        EngineLoadingIndicator(modelDisplayName = modelDisplayName)
    }
}

private data class ThinkingIndicatorSectionArgs(
    val indicatorState: IndicatorState.Thinking,
    val placement: MessageListIndicatorPlacement,
    val suppressDuplicateThoughtForHeader: Boolean,
    val hasStreamingThinkingSegment: Boolean,
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
    val onToggleThinkingSheet: () -> Unit,
)

@Composable
private fun ThinkingIndicatorSection(
    thinkingIndicatorSectionArgs: ThinkingIndicatorSectionArgs,
) {
    val showThinkingIndicator =
        when (thinkingIndicatorSectionArgs.placement) {
            is MessageListIndicatorPlacement.TopLevel ->
                transcriptLayoutShowsTopThinkingIndicator(thinkingIndicatorSectionArgs.indicatorState, thinkingIndicatorSectionArgs
                    .suppressDuplicateThoughtForHeader)
            is MessageListIndicatorPlacement.TranscriptTrailing ->
                transcriptLayoutShowsTrailingStatusIndicator(thinkingIndicatorSectionArgs.indicatorState, thinkingIndicatorSectionArgs
                    .hasStreamingThinkingSegment)
        }
    if (showThinkingIndicator) {
        ThinkingIndicator(
            elapsedSeconds = thinkingIndicatorSectionArgs.elapsedSeconds,
            isExpanded = thinkingIndicatorSectionArgs.isThinkingSheetVisible,
            onToggleDetails = thinkingIndicatorSectionArgs.onToggleThinkingSheet,
        )
    }
}

@Composable
private fun ProcessingIndicatorSection(
    indicatorState: IndicatorState.Processing,
    placement: MessageListIndicatorPlacement,
    hasTranscriptSegments: Boolean,
    hasStreamingThinkingSegment: Boolean,
) {
    val showProcessingIndicator =
        when (placement) {
            is MessageListIndicatorPlacement.TopLevel ->
                messageListShowsTopLevelStatusIndicator(indicatorState, hasTranscriptSegments)
            is MessageListIndicatorPlacement.TranscriptTrailing ->
                transcriptLayoutShowsTrailingStatusIndicator(indicatorState, hasStreamingThinkingSegment)
        }
    if (showProcessingIndicator) {
        ProcessingIndicator()
    }
}

@Composable
private fun ActiveToolCallIndicator(
    indicatorState: IndicatorState?,
    activeToolCallBanner: ToolCallBannerUi,
    elapsedSeconds: Int,
    isThinkingSheetVisible: Boolean,
    onToggleThinkingSheet: () -> Unit,
) {
    if (indicatorState is IndicatorState.Thinking) {
        ThinkingIndicator(
            elapsedSeconds = elapsedSeconds,
            isExpanded = isThinkingSheetVisible,
            toolCallBanner = activeToolCallBanner,
            onToggleDetails = onToggleThinkingSheet,
        )
    } else {
        ProcessingIndicator(toolCallBanner = activeToolCallBanner)
    }
}

private data class GeneratingIndicatorSectionArgs(
    val indicatorState: IndicatorState.Generating,
    val chatMode: ChatModeUi,
    val suppressDuplicateThoughtForHeader: Boolean,
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
    val onToggleThinkingSheet: () -> Unit,
)

@Composable
private fun GeneratingIndicatorSection(
    generatingIndicatorSectionArgs: GeneratingIndicatorSectionArgs,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (transcriptLayoutShowsAggregateThoughtForHeader(generatingIndicatorSectionArgs.indicatorState, generatingIndicatorSectionArgs
            .suppressDuplicateThoughtForHeader)) {
            ThoughtForHeader(
                modifier = Modifier.padding(top = 8.dp),
                durationText = formatThinkingDuration(generatingIndicatorSectionArgs.elapsedSeconds),
                isExpanded = generatingIndicatorSectionArgs.isThinkingSheetVisible,
                onViewFullThinking = generatingIndicatorSectionArgs.onToggleThinkingSheet,
            )
        }

        if (generatingIndicatorSectionArgs.chatMode == ChatModeUi.COUNCIL) {
            GeneratingIndicator()
        }
    }
}

private data class CompleteIndicatorSectionArgs(
    val indicatorState: IndicatorState.Complete,
    val suppressDuplicateThoughtForHeader: Boolean,
    val reserveCrewGeneratingSlot: Boolean,
    val elapsedSeconds: Int,
    val isThinkingSheetVisible: Boolean,
    val onToggleThinkingSheet: () -> Unit,
)

@Composable
private fun CompleteIndicatorSection(
    completeIndicatorSectionArgs: CompleteIndicatorSectionArgs,
) {
    if (transcriptLayoutShowsAggregateThoughtForHeader(completeIndicatorSectionArgs.indicatorState, completeIndicatorSectionArgs
        .suppressDuplicateThoughtForHeader)) {
        ThoughtForHeader(
            modifier = Modifier.padding(top = 8.dp),
            durationText = formatThinkingDuration(completeIndicatorSectionArgs.elapsedSeconds),
            isExpanded = completeIndicatorSectionArgs.isThinkingSheetVisible,
            onViewFullThinking = completeIndicatorSectionArgs.onToggleThinkingSheet,
        )
    }
    if (completeIndicatorSectionArgs.reserveCrewGeneratingSlot) {
        Spacer(modifier = Modifier.height(CrewGeneratingIndicatorReservedHeight))
    }
}
