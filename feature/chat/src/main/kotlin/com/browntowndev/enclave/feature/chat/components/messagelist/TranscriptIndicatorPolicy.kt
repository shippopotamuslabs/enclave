package com.browntowndev.enclave.feature.chat.components.messagelist

import com.browntowndev.enclave.feature.chat.IndicatorState

/**
 * When interleaved transcript rows render thinking, the top thinking indicator is omitted.
 */
internal fun transcriptLayoutShowsTopThinkingIndicator(
    indicatorState: IndicatorState?,
    suppressDuplicateThoughtForHeader: Boolean,
): Boolean = (indicatorState is IndicatorState.Thinking) && !suppressDuplicateThoughtForHeader

/**
 * Engine loading / processing strips are fallbacks before transcript rows exist.
 * Once interleaved transcript segments are present, they own status UI.
 */
internal fun messageListShowsTopLevelStatusIndicator(
    indicatorState: IndicatorState?,
    hasTranscriptSegments: Boolean,
): Boolean {
    if (hasTranscriptSegments) return false
    return (indicatorState is IndicatorState.EngineLoading) || (indicatorState is IndicatorState.Processing)
}

/**
 * Once transcript rows exist, active processing/thinking status belongs after the latest transcript
 * segment so previous thinking and answer text do not move. A running tool wave already shows its
 * live status in its collapsible (ENC-1479), so the trailing strip stays hidden then. A streaming
 * thought alone does not hide the trailing thinking strip (ENC-1482): the thought's collapsible
 * stays collapsed by default, so the trailing strip is the only ticking feedback at the bottom
 * of the screen during a long think. Processing keeps the wider rule: any running activity
 * (streaming thought or running wave) owns status UI.
 */
internal fun transcriptLayoutShowsTrailingStatusIndicator(
    indicatorState: IndicatorState?,
    hasRunningActivity: Boolean,
    hasRunningToolWave: Boolean,
): Boolean =
    when (indicatorState) {
        is IndicatorState.Processing -> !hasRunningActivity
        is IndicatorState.Thinking -> !hasRunningToolWave
        else -> false
    }

/**
 * Aggregate "Thought for …" header above the assistant body is omitted when transcript segments
 * already carry per-chunk headers.
 */
internal fun transcriptLayoutShowsAggregateThoughtForHeader(
    indicatorState: IndicatorState?,
    suppressDuplicateThoughtForHeader: Boolean,
): Boolean {
    if ((indicatorState == null) || suppressDuplicateThoughtForHeader) return false
    val raw =
        when (indicatorState) {
            is IndicatorState.Generating -> indicatorState.thinkingData?.thinkingRaw
            is IndicatorState.Complete -> indicatorState.thinkingData?.thinkingRaw
            else -> null
        }
    return !raw.isNullOrBlank()
}
