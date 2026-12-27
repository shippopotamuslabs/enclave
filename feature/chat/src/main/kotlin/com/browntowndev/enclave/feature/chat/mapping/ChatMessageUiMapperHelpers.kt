package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi

internal fun mapTranscriptSegmentsToUi(message: Message): List<TranscriptSegmentUi> {
    val segments = message.transcriptSegments
    if (segments.isEmpty()) return emptyList()
    val isMessageComplete = message.messageState == MessageState.COMPLETE
    val lastThinkingIndex = segments.indexOfLast { it is MessageTranscriptSegment.Thinking }
    val lastAnswerIndex = segments.indexOfLast { it is MessageTranscriptSegment.AssistantText }
    val durationOverrides = distributeThinkingDurationFromAggregate(message, segments)
    // ToolCalls segments render as one quiet row per wave at their ordinal (ENC-1197).
    return segments.mapIndexedNotNull { index, seg ->
        when (seg) {
            is MessageTranscriptSegment.Thinking -> {
                val durationSeconds =
                    durationOverrides[index]
                        ?: transcriptThinkingDurationSecondsForUi(seg)
                TranscriptSegmentUi.ThinkingBlock(
                    ordinal = seg.ordinal,
                    text = seg.text,
                    durationSeconds = durationSeconds,
                    thinkingStartTimeMs = seg.thinkingStartTime,
                    isStreaming =
                        !isMessageComplete &&
                            index == lastThinkingIndex &&
                            seg.thinkingEndTime == null,
                )
            }
            is MessageTranscriptSegment.AssistantText ->
                TranscriptSegmentUi.AnswerBlock(
                    ordinal = seg.ordinal,
                    text = seg.text,
                    isStreaming =
                        !isMessageComplete &&
                            index == lastAnswerIndex &&
                            message.messageState != MessageState.COMPLETE,
                )
            is MessageTranscriptSegment.ToolCalls ->
                if (seg.calls.isEmpty()) {
                    null
                } else {
                    TranscriptSegmentUi.ToolCallsRow(
                        ordinal = seg.ordinal,
                        label = ToolCallUiMapper.waveLabel(seg.calls),
                        isRunning = seg.calls.any { it.status == com.browntowndev.enclave.domain.model.chat.ToolCallStatus.RUNNING },
                        calls = seg.calls.map { ToolCallUiMapper.toCardUi(it) },
                        failedCount = ToolCallUiMapper.waveFailedCount(seg.calls),
                    )
                }
        }
    }
}

internal fun effectiveSegmentDurationSeconds(seg: MessageTranscriptSegment.Thinking): Long? {
    val start = seg.thinkingStartTime
    val end = seg.thinkingEndTime
    if (start == null || end == null || end < start) return null
    val ms = end - start
    return when {
        ms <= 0L -> null
        ms < 1000L -> 1L
        else -> ms / 1000
    }
}

internal fun transcriptThinkingDurationSecondsForUi(seg: MessageTranscriptSegment.Thinking): Long? {
    val stored = seg.thinkingDurationSeconds
    val fromTimestamps = effectiveSegmentDurationSeconds(seg)
    return when {
        stored != null && stored > 0L -> stored
        fromTimestamps != null -> fromTimestamps
        else -> stored
    }
}

internal fun distributeThinkingDurationFromAggregate(
    message: Message,
    segments: List<MessageTranscriptSegment>,
): Map<Int, Long> {
    val thinkingIndices =
        segments.mapIndexedNotNull { i, s -> i.takeIf { s is MessageTranscriptSegment.Thinking } }
    if (thinkingIndices.isEmpty()) return emptyMap()
    val allWeak =
        thinkingIndices.all { i ->
            val d = transcriptThinkingDurationSecondsForUi(segments[i] as MessageTranscriptSegment.Thinking)
            d == null || d == 0L
        }
    if (!allWeak) return emptyMap()
    val agg = aggregateThinkingDurationSeconds(message) ?: return emptyMap()
    if (agg <= 0L) return emptyMap()
    val n = thinkingIndices.size
    val base = agg / n
    val rem = (agg % n).toInt()
    return thinkingIndices
        .mapIndexed { idx, segIndex ->
            val extra = if (idx < rem) 1L else 0L
            segIndex to base + extra
        }.toMap()
}

internal fun aggregateThinkingDurationSeconds(message: Message): Long? {
    val stored = message.thinkingDurationSeconds
    val fromTimestamps = message.computedDurationSeconds
    return when {
        stored != null && stored > 0L -> stored
        fromTimestamps != null -> fromTimestamps
        else -> stored
    }
}

internal fun computeIndicatorState(message: Message): IndicatorState? {
    if (message.role == Role.USER) return IndicatorState.None

    return when (message.messageState) {
        MessageState.ENGINE_LOADING -> IndicatorState.EngineLoading
        MessageState.PROCESSING -> processingIndicatorState(message)
        MessageState.THINKING -> thinkingIndicatorState(message)
        MessageState.GENERATING -> generatingIndicatorState(message)
        MessageState.COMPLETE ->
            IndicatorState.Complete(thinkingData = thinkingDataOrNull(message))
    }
}

internal fun processingIndicatorState(message: Message): IndicatorState =
    if (message.hasOpenThinkingTranscriptSegment()) {
        thinkingIndicatorState(message)
    } else {
        IndicatorState.Processing
    }
