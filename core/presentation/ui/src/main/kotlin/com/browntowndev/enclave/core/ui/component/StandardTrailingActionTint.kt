package com.browntowndev.enclave.core.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.core.ui.component.ShimmerText
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens

/**
 * Semantic tint role for [StandardTrailingAction] — the ENC-976 all-naked
 * composer tint policy, encoded once here instead of as raw colors at each
 * call site. [StandardTrailingAction] resolves the role against
 * [MaterialTheme.colorScheme]; disabled actions always fall back to the
 * resting color at the standard disabled alpha, whatever the role.
 */
enum class StandardTrailingActionTint {
    /** Whitish onSurface — resting actions (mic, expand). */
    Resting,

    /** Primary — the send action and the enabled live-voice action (primary marks primary/active actions under the §2 bar rule). */
    Primary,

    /** Error — the stop action while recording or generating. */
    Error,
}

/** Resolves a [StandardTrailingActionTint] role to the icon tint for the current enabled state. */
@Composable
private fun StandardTrailingActionTint.resolvedIconTint(enabled: Boolean): Color {
    val colorScheme = MaterialTheme.colorScheme
    if (!enabled) return colorScheme.onSurface.copy(alpha = 0.38f)
    return when (this) {
        StandardTrailingActionTint.Resting -> colorScheme.onSurface
        StandardTrailingActionTint.Primary -> colorScheme.primary
        StandardTrailingActionTint.Error -> colorScheme.error
    }
}

/**
 * Naked trailing action for [UniversalInputBar]'s trailingAction slot
 * (send / mic / stop / live-voice / expand). Sean's all-naked composer call
 * (ENC-976, Dec 16 2026, chosen from rendered mockups) retired the last
 * composer container exception: these actions draw NO container — no fill,
 * no border, no shadow — and the icon tint alone carries the state.
 * Callers pick a semantic [StandardTrailingActionTint] role; the tint
 * policy itself lives in this component, not at the call sites.
 *
 * This is the composer member of the bar-icon family: the same naked
 * treatment as `EnclaveIconButton`'s default, at the larger
 * trailing-action size. For top bars, headers, and row overflow icons use
 * `EnclaveIconButton` directly.
 */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun StandardTrailingAction(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: StandardTrailingActionTint = StandardTrailingActionTint.Resting,
    description: String? = null,
) {
    EnclaveIconButton(
        onClick = onClick,
        icon = icon,
        contentDescription = description,
        modifier = modifier,
        enabled = enabled,
        size = EnclaveNeoTokens.trailingActionSize,
        backgroundColor = null,
        iconTint = tint.resolvedIconTint(enabled),
    )
}

/**
 * Painter overload of the naked trailing action for [UniversalInputBar]'s
 * trailingAction slot; same contract as the ImageVector overload
 * (ENC-976): no container, state carried by the icon tint alone.
 */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun StandardTrailingAction(
    painter: androidx.compose.ui.graphics.painter.Painter,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: StandardTrailingActionTint = StandardTrailingActionTint.Resting,
    description: String? = null,
) {
    EnclaveIconButton(
        onClick = onClick,
        icon = painter,
        contentDescription = description,
        modifier = modifier,
        enabled = enabled,
        size = EnclaveNeoTokens.trailingActionSize,
        backgroundColor = null,
        iconTint = tint.resolvedIconTint(enabled),
    )
}

/**
 * A shared placeholder that handles the transitions between idle, preparing, listening, and transcribing states.
 */
@Composable
fun UniversalVoicePromptPlaceholder(
    speechState: SpeechState,
    idlePlaceholder: String = "Enter the Enclave",
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        AnimatedContent(
            targetState = speechState,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "PlaceholderTransition",
            contentKey = { it::class },
        ) { target ->
            when (target) {
                is SpeechState.ModelLoading -> {
                    Text(
                        text = "Preparing microphone...",
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is SpeechState.Transcribing -> {
                    ShimmerText(
                        text = "Transcribing...",
                        baseColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        highlightColor = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                    )
                }
                is SpeechState.Listening -> {
                    Box(
                        modifier =
                            Modifier
                                .height(50.dp)
                                .fillMaxWidth()
                                .padding(end = 48.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        SoundWave(state = target)
                    }
                }
                // ENC-1166: cumulative interim transcript in the same
                // placeholder slot while the microphone stays hot.
                is SpeechState.Partial -> {
                    Text(
                        text = target.text,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                else -> {
                    Text(
                        text = idlePlaceholder,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
