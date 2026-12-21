package com.browntowndev.enclave.core.ui.component

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

/**
 * Bar metrics shared by the voice waveforms ([SoundWave] and the live-voice
 * overlay waveform). This object is the single home for the bar geometry;
 * the pure helpers below turn these metrics and a container size into bar
 * positions and heights, and [drawWaveformBars] draws with them.
 */
object WaveformBarMetrics {
    val barWidth = 4.dp
    val spacing = 3.dp
    val minBarHeight = 4.dp

    /** Effective volumes at or below this threshold draw in the silence color. */
    const val SILENCE_THRESHOLD = 0.01f
}

/** Distance between the starts of adjacent bars: bar width plus spacing. */
fun waveformBarStepPx(
    barWidthPx: Float,
    spacingPx: Float,
): Float = barWidthPx + spacingPx

/**
 * Number of whole bar slots that fit in [containerWidthPx]. Callers that
 * must never produce a zero count (very narrow containers) pass
 * [minimumOne] = true; [SoundWave] passes false and allows zero.
 */
fun waveformMaxBars(
    containerWidthPx: Float,
    barStepPx: Float,
    minimumOne: Boolean,
): Int {
    val maxBars = (containerWidthPx / barStepPx).toInt()
    return if (minimumOne) maxBars.coerceAtLeast(1) else maxBars
}

/** X of the first bar so [displayCount] bars end flush at the right edge. */
fun waveformStartXPx(
    containerWidthPx: Float,
    displayCount: Int,
    barStepPx: Float,
): Float = containerWidthPx - displayCount * barStepPx

/** X of the bar at window-relative [index]. */
fun waveformBarXPx(
    startXPx: Float,
    index: Int,
    barStepPx: Float,
): Float = startXPx + index * barStepPx

/** Bar height for [volume], clamped between [minBarHeightPx] and the container height. */
fun waveformBarHeightPx(
    volume: Float,
    containerHeightPx: Float,
    minBarHeightPx: Float,
): Float = (volume * containerHeightPx).coerceIn(minBarHeightPx, containerHeightPx)

/** Y of a vertically centered bar of [barHeightPx] inside [containerHeightPx]. */
fun waveformBarYPx(
    containerHeightPx: Float,
    barHeightPx: Float,
): Float = (containerHeightPx - barHeightPx) / 2f

/**
 * Draws [displayCount] right-aligned waveform bars. [volumeAt] supplies each
 * bar's effective volume by window-relative index (0 is the leftmost visible
 * bar): the same value drives the bar height and the silence predicate, so
 * callers pass their raw sample (SoundWave) or modulated sample (live voice).
 * A non-positive [displayCount] draws nothing.
 */
fun DrawScope.drawWaveformBars(
    displayCount: Int,
    activeColor: Color,
    silenceColor: Color,
    silenceThreshold: Float = WaveformBarMetrics.SILENCE_THRESHOLD,
    volumeAt: (index: Int) -> Float,
) {
    if (displayCount <= 0) return

    val barWidthPx = WaveformBarMetrics.barWidth.toPx()
    val spacingPx = WaveformBarMetrics.spacing.toPx()
    val barStepPx = waveformBarStepPx(barWidthPx, spacingPx)
    val startXPx = waveformStartXPx(size.width, displayCount, barStepPx)
    val minBarHeightPx = WaveformBarMetrics.minBarHeight.toPx()
    val cornerRadius = CornerRadius(barWidthPx / 2, barWidthPx / 2)

    for (index in 0 until displayCount) {
        val volume = volumeAt(index)
        val barHeightPx = waveformBarHeightPx(volume, size.height, minBarHeightPx)
        drawRoundRect(
            color = if (volume > silenceThreshold) activeColor else silenceColor,
            topLeft =
                Offset(
                    waveformBarXPx(startXPx, index, barStepPx),
                    waveformBarYPx(size.height, barHeightPx),
                ),
            size = Size(barWidthPx, barHeightPx),
            cornerRadius = cornerRadius,
        )
    }
}
