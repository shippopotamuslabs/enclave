package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Dense in-content icon action: message action rows, bubble actions, small
 * popup/overlay dismissals. Renders a small boxed tile (spec surface, subtle
 * shadow, muted onSurfaceVariant tint) at tile size.
 *
 * This is NOT the bar icon button: never use it on a top bar, header, or list
 * row that follows the bar treatment — use [EnclaveIconButton] there. The two
 * components are deliberately different sizes and treatments for different
 * jobs (ENC-976); do not add a third variant or restyle call sites locally.
 */
// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveSecondaryIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = EnclaveThemeAccessor.iconTileSize,
    backgroundColor: Color = MaterialTheme.colorScheme.surface,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    borderColor: Color = enclaveBorderColor(),
) {
    EnclaveIconButtonSurface(
        enclaveIconButtonSurfaceArgs = EnclaveIconButtonSurfaceArgs(
            onClick = onClick,
            enabled = enabled,
            size = size,
            backgroundColor = backgroundColor,
            borderColor = borderColor,
            withShadow = true,
            shadowOffset = EnclaveNeoTokens.subtleButtonShadowOffset,
            icon = {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
            )
        },
        ),
        modifier = modifier,
    )
}

/** Painter overload of [EnclaveSecondaryIconButton]; same contract. */
// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveSecondaryIconButton(
    onClick: () -> Unit,
    icon: Painter,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = EnclaveThemeAccessor.iconTileSize,
    backgroundColor: Color = MaterialTheme.colorScheme.surface,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    borderColor: Color = enclaveBorderColor(),
) {
    EnclaveIconButtonSurface(
        enclaveIconButtonSurfaceArgs = EnclaveIconButtonSurfaceArgs(
            onClick = onClick,
            enabled = enabled,
            size = size,
            backgroundColor = backgroundColor,
            borderColor = borderColor,
            withShadow = true,
            shadowOffset = EnclaveNeoTokens.subtleButtonShadowOffset,
            icon = {
            Icon(
                painter = icon,
                contentDescription = contentDescription,
                tint = iconTint,
            )
        },
        ),
        modifier = modifier,
    )
}

/**
 * The canonical bar icon button (ENC-976, Stratum parity): top app bars,
 * screen/sheet headers (back, close), list-row overflow icons, and composer
 * attach actions.
 *
 * Default treatment is NAKED: no container background, no border, no shadow —
 * the bar or row provides the surface, and the icon renders in the whitish
 * onSurface tint. Press feedback is the bounded ripple only. Primary/filled
 * color is reserved for active or selected states and for filled emphasis
 * elements (icon tiles, toggles, primary buttons); never pass
 * [androidx.compose.material3.ColorScheme.primary] as the resting tint here.
 *
 * A container is available only for the documented exceptions: pass a
 * non-null [backgroundColor] (and [withShadow] where the button floats over
 * scrolling content, e.g. the scroll-to-bottom FAB, or sits on a media
 * surface). [backgroundColor] is nullable precisely so naked is a stated
 * contract, not a sentinel value: null means no surface is drawn, and
 * [borderColor] / [withShadow] are container-only — they are ignored while
 * [backgroundColor] is null. Call sites must not restyle the default
 * locally; a new resting treatment belongs in this component as a
 * documented variant.
 *
 * Not for: dense in-content actions (use [EnclaveSecondaryIconButton]),
 * composer trailing actions such as send/mic (use `StandardTrailingAction`,
 * the naked composer member of this family at the larger trailing-action
 * size), or labeled buttons (use the `Enclave*Button` text components).
 *
 * Text-field trailing icons (e.g. password visibility) ARE a supported use
 * at [EnclaveNeoTokens.trailingActionSize] — best via
 * [EnclavePasswordVisibilityToggle] rather than calling this directly.
 */
// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = EnclaveNeoTokens.iconButtonSize,
    backgroundColor: Color? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = enclaveBorderColor(),
    withShadow: Boolean = false,
) {
    EnclaveIconButtonCore(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = size,
        backgroundColor = backgroundColor,
        borderColor = borderColor,
        withShadow = withShadow,
        iconContent = {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
            )
        },
    )
}

/** Painter overload of [EnclaveIconButton]; same contract. */
// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveIconButton(
    onClick: () -> Unit,
    icon: Painter,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = EnclaveNeoTokens.iconButtonSize,
    backgroundColor: Color? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = enclaveBorderColor(),
    withShadow: Boolean = false,
) {
    EnclaveIconButtonCore(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = size,
        backgroundColor = backgroundColor,
        borderColor = borderColor,
        withShadow = withShadow,
        iconContent = {
            Icon(
                painter = icon,
                contentDescription = contentDescription,
                tint = iconTint,
            )
        },
    )
}

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
private fun EnclaveIconButtonCore(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    size: Dp,
    backgroundColor: Color?,
    borderColor: Color,
    withShadow: Boolean,
    iconContent: @Composable () -> Unit,
) {
    EnclaveIconButtonSurface(
        enclaveIconButtonSurfaceArgs = EnclaveIconButtonSurfaceArgs(
            onClick = onClick,
            enabled = enabled,
            size = size,
            backgroundColor = backgroundColor,
            borderColor = borderColor,
            withShadow = withShadow,
            shadowOffset = enclaveButtonShadowOffset(),
            icon = iconContent,
        ),
        modifier = modifier,
    )
}

private data class EnclaveIconButtonSurfaceArgs(
    val onClick: () -> Unit,
    val enabled: Boolean,
    val size: Dp,
    val backgroundColor: Color?,
    val borderColor: Color,
    val withShadow: Boolean,
    val shadowOffset: Dp,
    val icon: @Composable () -> Unit,
)

/**
 * Single rendering path for both icon-button treatments (ENC-976). A null
 * [backgroundColor] is the naked treatment: no surface, border, or shadow is
 * drawn — the caller's bar/row is the surface — and the chain falls back to
 * a plain clip + clickable whose ripple stays bounded to the panel shape so
 * press feedback matches the container path. A non-null [backgroundColor]
 * draws the container via `enclaveSurfaceClipClickable`, and only then do
 * [borderColor] and [withShadow] apply.
 */
@Composable
private fun EnclaveIconButtonSurface(
    enclaveIconButtonSurfaceArgs: EnclaveIconButtonSurfaceArgs,
    modifier: Modifier,
) {
    val shadowColor = enclaveShadowColor()
    val interactionSource = remember { MutableInteractionSource() }
    val showShadow =
        enclaveIconButtonSurfaceArgs
            .backgroundColor != null && enclaveIconButtonSurfaceArgs
            
            
            
            .withShadow && enclaveIconButtonSurfaceArgs
            .enabled
    val panelShape = EnclaveThemeAccessor.shapes.panel

    Box(modifier = modifier) {
        Box(
            modifier =
                Modifier
                    .then(
                        if (showShadow) {
                            Modifier.padding(end =
                                enclaveIconButtonSurfaceArgs.shadowOffset, bottom = enclaveIconButtonSurfaceArgs.shadowOffset)
                        } else {
                            Modifier
                        },
                    ).size(enclaveIconButtonSurfaceArgs.size)
                    .semantics { role = Role.Button }
                    .then(
                        if (enclaveIconButtonSurfaceArgs.backgroundColor != null) {
                            Modifier.enclaveSurfaceClipClickable(
                                enclaveSurfaceClipClickableArgs = EnclaveSurfaceClipClickableArgs(
                                    indication = ripple(bounded = true),
                                    interactionSource = interactionSource,
                                    enabled = enclaveIconButtonSurfaceArgs.enabled,
                                    onClick = enclaveIconButtonSurfaceArgs.onClick,
                                    backgroundColor = enclaveIconButtonSurfaceArgs.backgroundColor,
                                    borderColor = enclaveIconButtonSurfaceArgs.borderColor,
                                    withShadow = showShadow,
                                    shadowColor = shadowColor,
                                    shadowOffset = enclaveIconButtonSurfaceArgs.shadowOffset,
                                ),
                                shape = panelShape,
                            )
                        } else {
                            Modifier
                                .clip(panelShape)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = ripple(bounded = true),
                                    enabled = enclaveIconButtonSurfaceArgs.enabled,
                                    onClick = enclaveIconButtonSurfaceArgs.onClick,
                                )
                        },
                    ),
            contentAlignment = Alignment.Center,
        ) {
            enclaveIconButtonSurfaceArgs.icon()
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveIconButtonPreview() {
    EnclaveTheme {
        EnclaveIconButton(
            onClick = {},
            icon = Icons.Default.Close,
            contentDescription = "Close",
        )
    }
}
