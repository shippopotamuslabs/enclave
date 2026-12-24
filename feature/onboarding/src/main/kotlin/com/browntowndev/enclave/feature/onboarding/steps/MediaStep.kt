@file:Suppress("MagicNumber")

package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.feature.onboarding.MediaConfigureCallbacks
import com.browntowndev.enclave.feature.onboarding.MediaConfigureUiState
import com.browntowndev.enclave.feature.onboarding.TtsConfigureCallbacks
import com.browntowndev.enclave.feature.onboarding.TtsConfigureUiState

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun MediaStep(
    isTtsConfigured: Boolean,
    ttsState: TtsConfigureUiState,
    mediaState: MediaConfigureUiState,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSkip: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val borderColor = enclaveBorderColor()
    var showTtsConfigure by remember { mutableStateOf(false) }
    var showMediaConfigure by remember { mutableStateOf(false) }

    if (showTtsConfigure) {
        TtsConfigureStep(
            ttsState = ttsState,
            onConfirm = {
                ttsState.callbacks.onConfirm()
                showTtsConfigure = false
            },
            onBack = { showTtsConfigure = false },
            modifier = modifier,
        )
        return
    }

    if (showMediaConfigure) {
        MediaConfigureStep(
            mediaState = mediaState,
            onConfirm = {
                mediaState.callbacks.onConfirm()
                showMediaConfigure = false
            },
            onBack = { showMediaConfigure = false },
            modifier = modifier,
        )
        return
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        MediaStepScrollableContent(
            mediaStepScrollableContentArgs = MediaStepScrollableContentArgs(
                scrollState = scrollState,
                isTtsConfigured = isTtsConfigured,
                mediaState = mediaState,
                borderColor = borderColor,
                onShowTtsConfigure = { showTtsConfigure = true },
                onSelectMediaCapability = { capability ->
                mediaState.callbacks.onCapabilitySelected(capability)
                showMediaConfigure = true
            },
            ),
        )
        MediaStepBottomBar(onPrevious = onPrevious, onNext = onNext, onSkip = onSkip)
    }

}

@Composable
private fun MediaStepHeader() {
    Spacer(modifier = Modifier.height(16.dp))
    Text(
        text = "MEDIA & OPTIONAL PLUGINS",
        style =
            EnclaveThemeAccessor.spec.typography.headlineSmall.copy(
                fontWeight = FontWeight.Black,
                letterSpacing = EnclaveThemeAccessor.spec.typography.onboardingHeadingLetterSpacing,
            ),
        color = EnclaveThemeAccessor.colors.accent,
    )
    Spacer(modifier = Modifier.height(12.dp))
    Text(
        text =
            "Customize your private assistant with optional capabilities. " +
                "These can also be configured or changed anytime later in Settings.",
        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
    Spacer(modifier = Modifier.height(24.dp))
}

private data class MediaStepScrollableContentArgs(
    val scrollState: androidx.compose.foundation.ScrollState,
    val isTtsConfigured: Boolean,
    val mediaState: MediaConfigureUiState,
    val borderColor: androidx.compose.ui.graphics.Color,
    val onShowTtsConfigure: () -> Unit,
    val onSelectMediaCapability: (MediaCapabilityUi) -> Unit,
)

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MediaStepScrollableContent(
    mediaStepScrollableContentArgs: MediaStepScrollableContentArgs,
) {
    Column(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(mediaStepScrollableContentArgs.scrollState),
    ) {
        MediaStepHeader()
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            PluginCard(
                title = "Text-to-Speech (TTS)",
                description =
                    "Generates high-quality voices using xAI, enabling Enclave " +
                        "to read messages and interact with you audibly.",
                isConfigured = mediaStepScrollableContentArgs.isTtsConfigured,
                borderColor = mediaStepScrollableContentArgs.borderColor,
                onClick = mediaStepScrollableContentArgs.onShowTtsConfigure,
            )
            PluginCard(
                title = "Image & Video Generation",
                description =
                    "Allows you to dynamically create beautiful images and videos " +
                        "directly inside your chats via xAI integration.",
                isConfigured = mediaStepScrollableContentArgs.mediaState.isConfigured,
                borderColor = mediaStepScrollableContentArgs.borderColor,
                onClick = { mediaStepScrollableContentArgs.onSelectMediaCapability(MediaCapabilityUi.IMAGE) },
            )
            PluginCard(
                title = "Music Generation",
                description =
                    "Enables dynamic music track creation in response to your prompts " +
                        "powered by Google AI model capabilities.",
                isConfigured = mediaStepScrollableContentArgs.mediaState.isConfigured,
                borderColor = mediaStepScrollableContentArgs.borderColor,
                onClick = { mediaStepScrollableContentArgs.onSelectMediaCapability(MediaCapabilityUi.MUSIC) },
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun MediaStepBottomBar(
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EnclaveSecondaryButton(
            text = "BACK",
            onClick = onPrevious,
            modifier = Modifier.weight(1f),
        )
        EnclaveSecondaryButton(
            text = "SKIP FOR NOW",
            onClick = onSkip,
            modifier = Modifier.weight(1.2f),
        )
        EnclavePrimaryButton(
            text = "CONTINUE",
            onClick = onNext,
            modifier = Modifier.weight(1.5f),
        )
    }
}

@Composable
private fun PluginCard(
    title: String,
    description: String,
    isConfigured: Boolean,
    borderColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = borderColor,
                ).clickable(onClick = onClick)
                .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = EnclaveThemeAccessor.spec.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = EnclaveThemeAccessor.colors.accent,
                modifier = Modifier.weight(1f),
            )
            if (isConfigured) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Configured",
                    tint = EnclaveThemeAccessor.colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = description,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (isConfigured) "Tap to reconfigure" else "Tap to configure",
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            color = EnclaveThemeAccessor.colors.accent,
        )
    }
}

@Preview(name = "MediaStep — Light", showBackground = true)
@Composable
internal fun MediaStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        MediaStep(
            isTtsConfigured = false,
            ttsState = TtsConfigureUiState(callbacks = TtsConfigureCallbacks.PREVIEW),
            mediaState =
                MediaConfigureUiState(
                    callbacks = MediaConfigureCallbacks.PREVIEW,
                ),
            onNext = {},
            onPrevious = {},
        )
    }
}

@Preview(name = "MediaStep — Dark", showBackground = true)
@Composable
internal fun MediaStepDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        MediaStep(
            isTtsConfigured = true,
            ttsState = TtsConfigureUiState(callbacks = TtsConfigureCallbacks.PREVIEW),
            mediaState =
                MediaConfigureUiState(
                    callbacks = MediaConfigureCallbacks.PREVIEW,
                ),
            onNext = {},
            onPrevious = {},
        )
    }
}
