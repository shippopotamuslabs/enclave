package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.application.port.media.SpeechState

private const val SOUND_WAVE_HISTORY_SIZE = 100

@Composable
fun SoundWave(
    state: SpeechState.Listening,
    modifier: Modifier = Modifier,
) {
    val history = remember { WaveformHistory(SOUND_WAVE_HISTORY_SIZE) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val silenceColor = MaterialTheme.colorScheme.surfaceVariant

    LaunchedEffect(state.volume) {
        val amplified = (state.volume * 8f).coerceIn(0f, 1f)
        // Each emission is recorded twice, matching the previous append.
        history.append(amplified)
        history.append(amplified)
    }

    Canvas(
        modifier = modifier.fillMaxSize(),
    ) {
        val barStepPx =
            waveformBarStepPx(WaveformBarMetrics.barWidth.toPx(), WaveformBarMetrics.spacing.toPx())
        val maxBars = waveformMaxBars(size.width, barStepPx, minimumOne = false)
        val displayCount = minOf(history.size, maxBars)
        val windowStart = history.windowStart(displayCount)

        drawWaveformBars(
            displayCount = displayCount,
            activeColor = primaryColor,
            silenceColor = silenceColor,
        ) { index ->
            history[windowStart + index]
        }
    }
}
