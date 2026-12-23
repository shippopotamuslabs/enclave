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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.WaveformBarMetrics
import com.browntowndev.enclave.core.ui.component.WaveformHistory
import com.browntowndev.enclave.core.ui.component.drawWaveformBars
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.waveformBarStepPx
import com.browntowndev.enclave.core.ui.component.waveformMaxBars
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private data class LiveVoiceDisplayState(
    val userCaption: String,
    val assistantCaption: String,
    val isMuted: Boolean,
    val rawAudioLevel: Float,
    val isConnecting: Boolean,
    val errorMessage: String?,
    val isAssistantSpeaking: Boolean,
    val activeToolCallBanner: ToolCallBannerUi?,
    val isAudioMotionActive: Boolean,
)

private fun LiveVoiceUiState.toDisplayState(): LiveVoiceDisplayState {
    val listeningState = this as? LiveVoiceUiState.Listening
    val speakingState = this as? LiveVoiceUiState.AssistantSpeaking
    val isConnecting = this is LiveVoiceUiState.Connecting
    val errorState = this as? LiveVoiceUiState.Error
    val isAssistantSpeaking = speakingState != null
    val isMuted = listeningState?.isMuted ?: speakingState?.isMuted ?: false
    val isAudioMotionActive =
        when {
            isConnecting || errorState != null -> false
            isAssistantSpeaking -> true
            listeningState != null -> !isMuted
            else -> false
        }
    return LiveVoiceDisplayState(
        userCaption = listeningState?.userCaption ?: speakingState?.userCaption.orEmpty(),
        assistantCaption = listeningState?.assistantCaption ?: speakingState?.assistantCaption.orEmpty(),
        isMuted = isMuted,
        rawAudioLevel = listeningState?.micLevel ?: speakingState?.audioLevel ?: 0f,
        isConnecting = isConnecting,
        errorMessage = errorState?.message,
        isAssistantSpeaking = isAssistantSpeaking,
        activeToolCallBanner =
            listeningState?.activeToolCallBanner ?: speakingState?.activeToolCallBanner,
        isAudioMotionActive = isAudioMotionActive,
    )
}

private fun statusTextFor(display: LiveVoiceDisplayState): String =
    when {
        display.isConnecting -> "Connecting..."
        display.errorMessage != null -> display.errorMessage
        display.isAssistantSpeaking -> "Assistant speaking"
        display.isMuted -> "Muted"
        else -> "Listening"
    }

@Composable
fun LiveVoiceOverlay(
    state: LiveVoiceUiState,
    onEnd: () -> Unit,
    onToggleMute: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val display = state.toDisplayState()
    val audioMotion =
        rememberLiveVoiceAudioMotion(
            audioLevel = display.rawAudioLevel,
            isActive = display.isAudioMotionActive,
        )

    var isUserCaptionExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(display.userCaption) {
        if (display.userCaption.isBlank()) isUserCaptionExpanded = false
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .statusBarsPadding()
                .navigationBarsPadding(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LiveVoiceMainColumn(
                display = display,
                audioMotion = audioMotion,
                isUserCaptionExpanded = isUserCaptionExpanded,
                onToggleUserCaptionExpanded = { isUserCaptionExpanded = !isUserCaptionExpanded },
            )

            LiveVoiceControlsRow(
                isMuted = display.isMuted,
                onToggleMute = onToggleMute,
                onEnd = onEnd,
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.LiveVoiceMainColumn(
    display: LiveVoiceDisplayState,
    audioMotion: LiveVoiceAudioMotion,
    isUserCaptionExpanded: Boolean,
    onToggleUserCaptionExpanded: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CONTENT_SECTION_SPACING_DP.dp),
    ) {
        LiveVoiceOrb(
            isConnecting = display.isConnecting,
            isSpeaking = display.isAssistantSpeaking,
            pulseLevel = audioMotion.displayLevel,
        )
        LiveVoiceWaveform(
            history = audioMotion.waveHistory,
            wavePhase = audioMotion.wavePhase,
            isActive = display.isAudioMotionActive,
            isAssistantSpeaking = display.isAssistantSpeaking,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .padding(horizontal = 16.dp),
        )
        Text(
            text = statusTextFor(display),
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        display.activeToolCallBanner?.let { banner ->
            LiveVoiceBanner(banner = banner)
        }
        LiveVoiceCaptionSection(
            userCaption = display.userCaption,
            assistantCaption = display.assistantCaption,
            isUserCaptionExpanded = isUserCaptionExpanded,
            onToggleUserCaptionExpanded = onToggleUserCaptionExpanded,
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
        )
    }
}

@Composable
private fun LiveVoiceBanner(banner: ToolCallBannerUi) {
    ToolCallBanner(
        banner = banner,
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = true,
                    shape = EnclaveThemeAccessor.shapes.panel,
                ).padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun LiveVoiceCaptionSection(
    userCaption: String,
    assistantCaption: String,
    isUserCaptionExpanded: Boolean,
    onToggleUserCaptionExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(CAPTION_CARD_SPACING_DP.dp),
        ) {
            LiveVoiceUserCaptionCard(
                text = userCaption,
                isExpanded = isUserCaptionExpanded,
                onToggleExpanded = onToggleUserCaptionExpanded,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (isUserCaptionExpanded) {
                                Modifier.weight(1f, fill = false)
                            } else {
                                Modifier
                            },
                        ),
            )
            LiveVoiceCaptionCard(
                label = "Assistant",
                text = assistantCaption,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
            )
        }
    }
}

@Composable
private fun LiveVoiceControlsRow(
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(top = CAPTION_TO_CONTROLS_GAP_DP.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EnclaveIconButton(
            onClick = onToggleMute,
            icon = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
            contentDescription = if (isMuted) "Unmute microphone" else "Mute microphone",
            size = 52.dp,
        )
        EnclavePrimaryButton(
            text = "End",
            onClick = onEnd,
            modifier = Modifier.weight(1f),
        )
    }
}

private data class LiveVoiceAudioMotion(
    val displayLevel: Float,
    val waveHistory: WaveformHistory,
    val wavePhase: Int,
)

@Composable
private fun rememberLiveVoiceAudioMotion(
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
private fun rememberInfinitePulse(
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
private fun rememberDeferredOrbPulse(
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
private fun LiveVoiceOrb(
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
private fun LiveVoiceWaveform(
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

@Composable
private fun LiveVoiceUserCaptionCard(
    text: String,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val displayText = text.ifBlank { "..." }
    var isTruncatable by remember { mutableStateOf(false) }
    val showChevron = isTruncatable || isExpanded

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = true,
                    shape = EnclaveThemeAccessor.shapes.panel,
                ).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UserCaptionHeader(
            showChevron = showChevron,
            isExpanded = isExpanded,
            onToggleExpanded = onToggleExpanded,
        )
        if (isExpanded) {
            ExpandedCaptionText(
                displayText = displayText,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
            )
        } else {
            CollapsedCaptionText(
                displayText = displayText,
                isExpanded = isExpanded,
                isTruncatable = isTruncatable,
                onTruncatableChange = { truncated ->
                    if (truncated != isTruncatable) {
                        isTruncatable = truncated
                    }
                },
            )
        }
    }
}

@Composable
private fun UserCaptionHeader(
    showChevron: Boolean,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "You",
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.accent,
        )
        if (showChevron) {
            EnclaveSecondaryIconButton(
                onClick = onToggleExpanded,
                icon =
                    if (isExpanded) {
                        Icons.Default.KeyboardArrowUp
                    } else {
                        Icons.Default.KeyboardArrowDown
                    },
                contentDescription =
                    if (isExpanded) "Collapse caption" else "Expand caption",
                size = 40.dp,
                iconTint = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

@Composable
private fun ExpandedCaptionText(
    displayText: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier,
    ) {
        Text(
            text = displayText,
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textPrimary,
            textAlign = TextAlign.Start,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
        )
    }
}

@Composable
private fun CollapsedCaptionText(
    displayText: String,
    isExpanded: Boolean,
    isTruncatable: Boolean,
    onTruncatableChange: (Boolean) -> Unit,
) {
    Text(
        text = displayText,
        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
        color = EnclaveThemeAccessor.colors.textPrimary,
        textAlign = TextAlign.Start,
        modifier = Modifier.fillMaxWidth(),
        maxLines = USER_CAPTION_MAX_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout ->
            if (!isExpanded) {
                val truncated = layout.lineCount >= USER_CAPTION_MAX_LINES
                if (truncated != isTruncatable) {
                    onTruncatableChange(truncated)
                }
            }
        },
    )
}

@Composable
private fun LiveVoiceCaptionCard(
    label: String,
    text: String,
    modifier: Modifier = Modifier,
) {
    val displayText = text.ifBlank { "..." }
    val scrollState = rememberScrollState()

    LaunchedEffect(displayText) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = true,
                    shape = EnclaveThemeAccessor.shapes.panel,
                ).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.accent,
        )
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
        ) {
            Text(
                text = displayText,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textPrimary,
                textAlign = TextAlign.Start,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState),
            )
        }
    }
}

private fun modulateBarVolume(
    volume: Float,
    barIndex: Int,
    wavePhase: Int,
): Float {
    val wobble = sin(barIndex * 0.9f + wavePhase * 0.32f)
    val multiplier = 0.55f + ((wobble + 1f) * 0.225f)
    return (volume * multiplier).coerceIn(0f, 1f)
}

private const val LIVE_VOICE_LEVEL_GAIN = 8f
private const val WAVE_SAMPLE_INTERVAL_MS = 50L
private const val WAVE_HISTORY_SIZE = 100
private const val LEVEL_SMOOTHING_ALPHA = 0.55f
private const val ORB_PULSE_ANIMATION_MS = 80
private const val ORB_SPEAKING_ANIMATION_MS = 45
private const val ORB_OUTER_SIZE_DP = 120
private const val ORB_INNER_MIN_DP = 40
private const val ORB_INNER_RANGE_DP = 48
private const val ORB_INNER_MAX_DP = ORB_INNER_MIN_DP + ORB_INNER_RANGE_DP
private const val ORB_RING_ALPHA = 0.22f
private const val ORB_INNER_ALPHA = 0.9f
private const val SILENCE_ORB_PULSE = 0.04f
private const val MIN_LISTENING_ORB_PULSE = 0.1f
private const val CONNECTING_ORB_PULSE_INITIAL_VALUE = 0.25f
private const val CONNECTING_ORB_PULSE_TARGET_VALUE = 0.85f
private const val CONNECTING_ORB_PULSE_DURATION_MS = 900
private const val IDLE_WAVE_LEVEL = 0.04f
private const val IDLE_WAVE_PULSE_TARGET_VALUE = 0.14f
private const val IDLE_WAVE_PULSE_DURATION_MS = 700
private const val CAPTION_CARD_SPACING_DP = 12
private const val CAPTION_TO_CONTROLS_GAP_DP = 20
private const val CONTENT_SECTION_SPACING_DP = 20
private const val USER_CAPTION_MAX_LINES = 3

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Listening",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
private fun LiveVoiceOverlayListeningPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.Listening(
                    userCaption = "Turn on the lights",
                    assistantCaption = "",
                    isMuted = false,
                    micLevel = 0.6f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Assistant Speaking",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
private fun LiveVoiceOverlayAssistantSpeakingPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.AssistantSpeaking(
                    userCaption = "Tell me a joke",
                    assistantCaption = "Why did the developer go broke?",
                    isMuted = false,
                    audioLevel = 0.45f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Long Assistant Caption",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
private fun LiveVoiceOverlayLongAssistantCaptionPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.AssistantSpeaking(
                    userCaption = "Summarize the history of computing.",
                    assistantCaption =
                        "Computing began with mechanical devices like the abacus, evolved through " +
                            "Babbage's analytical engine, and accelerated with electronic computers " +
                            "such as ENIAC. The transistor and integrated circuit made machines smaller " +
                            "and cheaper, leading to personal computers, the internet, mobile devices, " +
                            "and modern AI systems that now assist us in conversation.",
                    isMuted = false,
                    audioLevel = 0.45f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Connecting",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
private fun LiveVoiceOverlayConnectingPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state = LiveVoiceUiState.Connecting,
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Long User Caption",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
private fun LiveVoiceOverlayLongUserCaptionPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.Listening(
                    userCaption = "The weather today is quite warm and sunny. I was wondering if you " +
                        "could help me plan a picnic. Maybe we could find a nice spot in the park " +
                        "near the lake. What foods do you think would work best for an outdoor " +
                        "picnic on a warm day like this?",
                    assistantCaption = "",
                    isMuted = false,
                    micLevel = 0.3f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Long User And Assistant",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
private fun LiveVoiceOverlayLongUserAndAssistantPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.AssistantSpeaking(
                    userCaption = "Summarize the entire history of computing from mechanical devices " +
                        "to modern AI systems and explain how each era influenced the next.",
                    assistantCaption = "Computing began with mechanical devices like the abacus, " +
                        "evolved through Babbage's analytical engine, and accelerated with electronic " +
                        "computers such as ENIAC. The transistor and integrated circuit made machines " +
                        "smaller and cheaper, leading to personal computers, the internet, mobile " +
                        "devices, and modern AI systems that now assist us in conversation.",
                    isMuted = false,
                    audioLevel = 0.45f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}

@Preview(
    showBackground = true,
    name = "Live Voice Overlay Empty Captions",
    device = Devices.PIXEL_6,
    showSystemUi = true,
)
@Composable
private fun LiveVoiceOverlayEmptyCaptionsPreview() {
    EnclaveTheme {
        LiveVoiceOverlay(
            state =
                LiveVoiceUiState.Listening(
                    userCaption = "",
                    assistantCaption = "",
                    isMuted = false,
                    micLevel = 0f,
                ),
            onEnd = {},
            onToggleMute = {},
        )
    }
}
