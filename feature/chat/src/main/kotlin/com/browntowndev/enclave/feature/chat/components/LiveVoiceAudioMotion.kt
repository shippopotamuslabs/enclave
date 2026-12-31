package com.browntowndev.enclave.feature.chat.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.WaveformBarMetrics
import com.browntowndev.enclave.core.ui.component.WaveformHistory
import com.browntowndev.enclave.core.ui.component.drawWaveformBars
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.waveformBarStepPx
import com.browntowndev.enclave.core.ui.component.waveformMaxBars
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.sin

@Composable
internal fun rememberLiveVoiceAudioMotion(
    audioLevel: Float,
    isActive: Boolean,
): LiveVoiceAudioMotion {
    val latestLevel = rememberUpdatedState(audioLevel)
    var displayLevel by remember { mutableFloatStateOf(0f) }
    val waveHistory = remember { WaveformHistory(WAVE_HISTORY_SIZE) }
    var wavePhase by remember { mutableIntStateOf(0) }

    LaunchedEffect(isActive) {
        if (!isActive) {
            displayLevel = 0f
            waveHistory.clear()
            wavePhase = 0
            return@LaunchedEffect
        }
        var smoothedLevel = 0f
        while (isActive) {
            val target = (latestLevel.value * LIVE_VOICE_LEVEL_GAIN).coerceIn(0f, 1f)
            smoothedLevel += (target - smoothedLevel) * LEVEL_SMOOTHING_ALPHA
            displayLevel = smoothedLevel
            waveHistory.append(smoothedLevel)
            wavePhase += 1
            delay(WAVE_SAMPLE_INTERVAL_MS)
        }
    }

    return LiveVoiceAudioMotion(
        displayLevel = displayLevel,
        waveHistory = waveHistory,
        wavePhase = wavePhase,
    )
}

@Composable
internal fun rememberInfinitePulse(
    active: Boolean,
    initialValue: Float,
    targetValue: Float,
    durationMillis: Int,
    label: String,
): State<Float>? {
    if (!active) return null
    val infiniteTransition = rememberInfiniteTransition(label = label)
    return infiniteTransition.animateFloat(
        initialValue = initialValue,
        targetValue = targetValue,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = durationMillis),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "${label}Value",
    )
}

@Composable
internal fun rememberDeferredOrbPulse(
    isConnecting: Boolean,
    isSpeaking: Boolean,
    pulseLevel: Float,
    connectingPulseState: State<Float>?,
): Animatable<Float, AnimationVector1D> {
    val latestPulseLevel = rememberUpdatedState(pulseLevel)
    val latestIsSpeaking = rememberUpdatedState(isSpeaking)

    fun targetPulse(
        connectingPulse: Float?,
        level: Float,
        speaking: Boolean,
    ): Float =
        when {
            connectingPulse != null -> connectingPulse
            speaking -> level.coerceIn(SILENCE_ORB_PULSE, 1f)
            else -> level.coerceIn(MIN_LISTENING_ORB_PULSE, 1f)
        }

    // Initial value mirrors the first target, as animateFloatAsState snapped to it.
    val pulseAnimatable =
        remember {
            Animatable(
                targetPulse(
                    connectingPulse =
                        if (isConnecting) CONNECTING_ORB_PULSE_INITIAL_VALUE else null,
                    level = pulseLevel,
                    speaking = isSpeaking,
                ),
            )
        }
    LaunchedEffect(connectingPulseState) {
        snapshotFlow {
            targetPulse(
                connectingPulse = connectingPulseState?.value,
                level = latestPulseLevel.value,
                speaking = latestIsSpeaking.value,
            )
        }.collectLatest { targetPulse ->
            val durationMillis =
                if (latestIsSpeaking.value) ORB_SPEAKING_ANIMATION_MS else ORB_PULSE_ANIMATION_MS
            pulseAnimatable.animateTo(
                targetValue = targetPulse,
                animationSpec = tween(durationMillis = durationMillis),
            )
        }
    }
    return pulseAnimatable
}

@Composable
internal fun LiveVoiceOrb(
    isConnecting: Boolean,
    isSpeaking: Boolean,
    pulseLevel: Float,
    modifier: Modifier = Modifier,
) {
    val connectingPulseState =
        rememberInfinitePulse(
            active = isConnecting,
            initialValue = CONNECTING_ORB_PULSE_INITIAL_VALUE,
            targetValue = CONNECTING_ORB_PULSE_TARGET_VALUE,
            durationMillis = CONNECTING_ORB_PULSE_DURATION_MS,
            label = "liveVoiceConnectingPulse",
        )
    val pulseAnimatable =
        rememberDeferredOrbPulse(
            isConnecting = isConnecting,
            isSpeaking = isSpeaking,
            pulseLevel = pulseLevel,
            connectingPulseState = connectingPulseState,
        )
    val orbColor =
        when {
            isSpeaking -> EnclaveThemeAccessor.colors.textMuted
            else -> EnclaveThemeAccessor.colors.accent
        }

    Box(
        modifier =
            modifier
                .size(ORB_OUTER_SIZE_DP.dp)
                .clip(CircleShape)
                .enclaveSurface(
                    backgroundColor = orbColor.copy(alpha = ORB_RING_ALPHA),
                    borderColor = enclaveBorderColor(),
                    withShadow = true,
                    shape = CircleShape,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(ORB_INNER_MAX_DP.dp)
                    .graphicsLayer {
                        val pulseScale =
                            (ORB_INNER_MIN_DP + pulseAnimatable.value * ORB_INNER_RANGE_DP) /
                                ORB_INNER_MAX_DP.toFloat()
                        scaleX = pulseScale
                        scaleY = pulseScale
                    }.clip(CircleShape)
                    .background(orbColor.copy(alpha = ORB_INNER_ALPHA)),
        )
    }
}

@Composable
internal fun LiveVoiceWaveform(
    history: WaveformHistory,
    wavePhase: Int,
    isActive: Boolean,
    isAssistantSpeaking: Boolean,
    modifier: Modifier = Modifier,
) {
    val activeColor =
        if (isAssistantSpeaking) {
            EnclaveThemeAccessor.colors.textMuted
        } else {
            EnclaveThemeAccessor.colors.accent
        }
    val silenceColor = EnclaveThemeAccessor.colors.surfaceSunken
    val idlePulseState =
        rememberInfinitePulse(
            active = !isActive,
            initialValue = IDLE_WAVE_LEVEL,
            targetValue = IDLE_WAVE_PULSE_TARGET_VALUE,
            durationMillis = IDLE_WAVE_PULSE_DURATION_MS,
            label = "liveVoiceIdleWavePulse",
        )

    Canvas(modifier = modifier.fillMaxSize()) {
        val idlePulse = idlePulseState?.value
        val barStepPx =
            waveformBarStepPx(WaveformBarMetrics.barWidth.toPx(), WaveformBarMetrics.spacing.toPx())
        val maxBars = waveformMaxBars(size.width, barStepPx, minimumOne = true)
        // Window-relative indices preserve the modulateBarVolume phase alignment.
        val displayCount = if (isActive) minOf(history.size, maxBars) else maxBars
        val windowStart = history.windowStart(displayCount)

        drawWaveformBars(
            displayCount = displayCount,
            activeColor = activeColor,
            silenceColor = silenceColor,
        ) { index ->
            val volume =
                if (isActive) {
                    history[windowStart + index]
                } else {
                    val phase = index.toFloat() / maxBars
                    (idlePulse ?: IDLE_WAVE_LEVEL) * (0.6f + phase * 0.4f)
                }
            modulateBarVolume(volume, index, wavePhase)
        }
    }
}

internal fun modulateBarVolume(
    volume: Float,
    barIndex: Int,
    wavePhase: Int,
): Float {
    val wobble = sin(barIndex * 0.9f + wavePhase * 0.32f)
    val multiplier = 0.55f + ((wobble + 1f) * 0.225f)
    return (volume * multiplier).coerceIn(0f, 1f)
}

internal const val LIVE_VOICE_LEVEL_GAIN = 8f
internal const val WAVE_SAMPLE_INTERVAL_MS = 50L
internal const val WAVE_HISTORY_SIZE = 100
internal const val LEVEL_SMOOTHING_ALPHA = 0.55f
internal const val ORB_PULSE_ANIMATION_MS = 80
internal const val ORB_SPEAKING_ANIMATION_MS = 45
internal const val ORB_OUTER_SIZE_DP = 120
internal const val ORB_INNER_MIN_DP = 40
internal const val ORB_INNER_RANGE_DP = 48
internal const val ORB_INNER_MAX_DP = ORB_INNER_MIN_DP + ORB_INNER_RANGE_DP
internal const val ORB_RING_ALPHA = 0.22f
internal const val ORB_INNER_ALPHA = 0.9f
internal const val SILENCE_ORB_PULSE = 0.04f
internal const val MIN_LISTENING_ORB_PULSE = 0.1f
internal const val CONNECTING_ORB_PULSE_INITIAL_VALUE = 0.25f
internal const val CONNECTING_ORB_PULSE_TARGET_VALUE = 0.85f
internal const val CONNECTING_ORB_PULSE_DURATION_MS = 900
internal const val IDLE_WAVE_LEVEL = 0.04f
internal const val IDLE_WAVE_PULSE_TARGET_VALUE = 0.14f
internal const val IDLE_WAVE_PULSE_DURATION_MS = 700

internal data class LiveVoiceAudioMotion(
    val displayLevel: Float,
    val waveHistory: WaveformHistory,
    val wavePhase: Int,
)

