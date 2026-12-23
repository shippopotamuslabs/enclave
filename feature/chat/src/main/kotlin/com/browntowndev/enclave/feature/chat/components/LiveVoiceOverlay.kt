package com.browntowndev.enclave.feature.chat.components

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.WaveformHistory
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi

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

internal data class LiveVoiceAudioMotion(
    val displayLevel: Float,
    val waveHistory: WaveformHistory,
    val wavePhase: Int,
)
