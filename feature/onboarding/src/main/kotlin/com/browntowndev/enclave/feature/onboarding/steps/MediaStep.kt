@file:Suppress("MagicNumber")

package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveTokens
import com.browntowndev.enclave.core.ui.theme.ShippopotamusComponentMetrics
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.core.ui.theme.accentGradientSpanStyle
import com.browntowndev.enclave.feature.onboarding.MediaConfigureCallbacks
import com.browntowndev.enclave.feature.onboarding.MediaConfigureUiState
import com.browntowndev.enclave.feature.onboarding.TtsConfigureCallbacks
import com.browntowndev.enclave.feature.onboarding.TtsConfigureUiState

/**
 * Media & plugins step (ENC-1376): BYOK override picker over the entitled
 * Enclave Cloud baseline. Each row opens the existing per-capability
 * configure flow unchanged; a confirmed override names itself on the row,
 * anything else reads as Included (truthful since ENC-1451 made this flow
 * entitled-only). The media draft holds one capability at a time, so the
 * Image & Video and Music rows share the media override: whichever
 * capability the draft currently carries is the overridden one.
 */
@Composable
fun MediaStep(
    ttsState: TtsConfigureUiState,
    mediaState: MediaConfigureUiState,
    callbacks: MediaStepCallbacks,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    var pane by remember { mutableStateOf(MediaStepPane.LIST) }

    // ENC-1376: the draft's asset name wins when set; the provider kind is
    // the fallback label the existing state carries. Never a raw key.
    val mediaOverrideLabel =
        if (mediaState.isConfigured) {
            overrideChipLabel(mediaState.draft.displayName, mediaState.draft.provider)
        } else {
            null
        }
    val isMusicDraft = mediaState.draft.capability == MediaCapabilityUi.MUSIC

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(
                    horizontal = EnclaveThemeAccessor.screenHorizontalPadding,
                    vertical = ShippopotamusSpacing.s24,
                ),
    ) {
        // ENC-1376: FULL flow segment 3 of 4, pinned above the pane so the
        // configure sub-steps keep the timeline.
        OnboardingTimelineBar(OnboardingTimelineStep.MEDIA)
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        MediaStepBody(
            mediaStepBodyArgs =
                MediaStepBodyArgs(
                    scrollState = scrollState,
                    ttsState = ttsState,
                    mediaState = mediaState,
                    ttsOverrideLabel =
                        if (ttsState.isConfigured) {
                            overrideChipLabel(ttsState.draft.displayName, ttsState.draft.provider)
                        } else {
                            null
                        },
                    imageVideoOverrideLabel = mediaOverrideLabel.takeUnless { isMusicDraft },
                    musicOverrideLabel = mediaOverrideLabel.takeIf { isMusicDraft },
                    pane = pane,
                    onPaneChange = { pane = it },
                    onPrevious = callbacks.onPrevious,
                    onNext = callbacks.onNext,
                ),
        )
    }
}

private enum class MediaStepPane {
    LIST,
    TTS,
    MEDIA,
}

private data class MediaStepBodyArgs(
    val scrollState: androidx.compose.foundation.ScrollState,
    val ttsState: TtsConfigureUiState,
    val mediaState: MediaConfigureUiState,
    val ttsOverrideLabel: String?,
    val imageVideoOverrideLabel: String?,
    val musicOverrideLabel: String?,
    val pane: MediaStepPane,
    val onPaneChange: (MediaStepPane) -> Unit,
    val onPrevious: () -> Unit,
    val onNext: () -> Unit,
)

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MediaStepBody(
    mediaStepBodyArgs: MediaStepBodyArgs,
) {
    val args = mediaStepBodyArgs
    // ENC-1376 D1: Back from a configure pane restores the snapshot taken
    // when the pane opened, so peeking cannot destroy a confirmed
    // override; Confirm keeps the edit and drops the snapshot.
    when (args.pane) {
        MediaStepPane.TTS ->
            TtsConfigureStep(
                ttsState = args.ttsState,
                onConfirm = {
                    args.ttsState.callbacks.onConfirm()
                    args.onPaneChange(MediaStepPane.LIST)
                },
                onBack = {
                    args.ttsState.callbacks.onConfigureBack()
                    args.onPaneChange(MediaStepPane.LIST)
                },
                modifier = Modifier.weight(1f),
            )
        MediaStepPane.MEDIA ->
            MediaConfigureStep(
                mediaState = args.mediaState,
                onConfirm = {
                    args.mediaState.callbacks.onConfirm()
                    args.onPaneChange(MediaStepPane.LIST)
                },
                onBack = {
                    args.mediaState.callbacks.onConfigureBack()
                    args.onPaneChange(MediaStepPane.LIST)
                },
                modifier = Modifier.weight(1f),
            )
        MediaStepPane.LIST -> {
            MediaStepScrollableContent(
                mediaStepScrollableContentArgs =
                    MediaStepScrollableContentArgs(
                        scrollState = args.scrollState,
                        ttsOverrideLabel = args.ttsOverrideLabel,
                        imageVideoOverrideLabel = args.imageVideoOverrideLabel,
                        musicOverrideLabel = args.musicOverrideLabel,
                        onShowTtsConfigure = {
                            args.ttsState.callbacks.onConfigureOpened()
                            args.onPaneChange(MediaStepPane.TTS)
                        },
                        onSelectMediaCapability = { capability ->
                            args.mediaState.callbacks.onCapabilitySelected(capability)
                            args.onPaneChange(MediaStepPane.MEDIA)
                        },
                    ),
            )
            MediaStepBottomBar(onPrevious = args.onPrevious, onNext = args.onNext)
        }
    }
}

// ENC-1376: chip naming for an overridden capability — the user-chosen
// asset name when set, otherwise the provider kind from the same draft.
private fun overrideChipLabel(
    displayName: String,
    provider: ApiProviderUi,
): String = "Your key · ${displayName.takeIf { it.isNotBlank() } ?: provider.displayName}"

@Composable
private fun MediaStepHeader() {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    Text(
        text = "OPTIONAL · BYOK OVERRIDES",
        style =
            typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = EnclaveTokens.sectionHeaderLetterSpacing,
            ),
        color = colors.accent,
    )
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
    Text(
        text = "Media &",
        style = typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
        color = colors.textPrimary,
    )
    // ENC-1376 (C17 extended): headline line 2 carries the accent gradient.
    Text(
        text =
            buildAnnotatedString {
                withStyle(accentGradientSpanStyle()) {
                    append("plugins.")
                }
            },
        style = typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
        color = colors.textPrimary,
    )
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
    Text(
        text = "Bring your own API keys to use them instead of Enclave Cloud.",
        style = typography.bodyLarge,
        color = colors.textMuted,
    )
    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))
}

private data class MediaStepScrollableContentArgs(
    val scrollState: androidx.compose.foundation.ScrollState,
    val ttsOverrideLabel: String?,
    val imageVideoOverrideLabel: String?,
    val musicOverrideLabel: String?,
    val onShowTtsConfigure: () -> Unit,
    val onSelectMediaCapability: (MediaCapabilityUi) -> Unit,
)

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MediaStepScrollableContent(
    mediaStepScrollableContentArgs: MediaStepScrollableContentArgs,
) {
    val args = mediaStepScrollableContentArgs
    Column(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(args.scrollState),
    ) {
        MediaStepHeader()
        MediaCapabilitiesPanel(
            ttsOverrideLabel = args.ttsOverrideLabel,
            imageVideoOverrideLabel = args.imageVideoOverrideLabel,
            musicOverrideLabel = args.musicOverrideLabel,
            onShowTtsConfigure = args.onShowTtsConfigure,
            onSelectMediaCapability = args.onSelectMediaCapability,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        Text(
            text =
                "Overrides apply per capability. Anything you don't override " +
                    "keeps using Enclave Cloud.",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24))
    }
}

@Composable
private fun MediaStepBottomBar(
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = ShippopotamusSpacing.s16),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        EnclaveTextButton(
            text = "Back",
            onClick = onPrevious,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        // ENC-1376: Continue is the only forward action (fixed-width pill);
        // the width rides a Box because the primary button fills its parent.
        Box(modifier = Modifier.width(ShippopotamusComponentMetrics.buttonWidthLarge)) {
            EnclavePrimaryButton(
                text = "Continue",
                onClick = onNext,
                modifier = Modifier.height(ShippopotamusComponentMetrics.buttonHeightLarge),
            )
        }
    }
}

@Preview(name = "MediaStep — Light", showBackground = true)
@Composable
internal fun MediaStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        MediaStep(
            ttsState = TtsConfigureUiState(callbacks = TtsConfigureCallbacks.PREVIEW),
            mediaState =
                MediaConfigureUiState(
                    callbacks = MediaConfigureCallbacks.PREVIEW,
                ),
            callbacks =
                MediaStepCallbacks(
                    onNext = {},
                    onPrevious = {},
                ),
        )
    }
}

@Preview(name = "MediaStep — Dark", showBackground = true)
@Composable
internal fun MediaStepDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        MediaStep(
            ttsState =
                TtsConfigureUiState(
                    isConfigured = true,
                    draft =
                        TtsProviderAssetUi(
                            displayName = "Sarah",
                            provider = ApiProviderUi.XAI,
                        ),
                    callbacks = TtsConfigureCallbacks.PREVIEW,
                ),
            mediaState =
                MediaConfigureUiState(
                    callbacks = MediaConfigureCallbacks.PREVIEW,
                ),
            callbacks =
                MediaStepCallbacks(
                    onNext = {},
                    onPrevious = {},
                ),
        )
    }
}
