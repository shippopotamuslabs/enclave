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
        onClick = onClick,
        modifier = modifier,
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
    )
}

/** Painter overload of [EnclaveSecondaryIconButton]; same contract. */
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
        onClick = onClick,
        modifier = modifier,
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
 * A container is available only for the documented exceptions: pass an
 * explicit [backgroundColor] (and [withShadow] where the button floats over
 * scrolling content, e.g. the scroll-to-bottom FAB, or sits on a media
 * surface). Call sites must not restyle the default locally; a new resting
 * treatment belongs in this component as a documented variant.
 *
 * Not for: dense in-content actions (use [EnclaveSecondaryIconButton]),
 * filled composer trailing actions such as send/mic (use
 * `StandardTrailingAction`), or labeled buttons (use the `Enclave*Button`
 * text components).
 */
@Composable
fun EnclaveIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = EnclaveNeoTokens.iconButtonSize,
    backgroundColor: Color = Color.Transparent,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = enclaveBorderColor(),
    withShadow: Boolean = false,
) {
    EnclaveIconButtonSurface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = size,
        backgroundColor = backgroundColor,
        borderColor = borderColor,
        withShadow = withShadow,
        shadowOffset = enclaveButtonShadowOffset(),
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
            )
        },
    )
}

/** Painter overload of [EnclaveIconButton]; same contract. */
@Composable
fun EnclaveIconButton(
    onClick: () -> Unit,
    icon: Painter,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = EnclaveNeoTokens.iconButtonSize,
    backgroundColor: Color = Color.Transparent,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = enclaveBorderColor(),
    withShadow: Boolean = false,
) {
    EnclaveIconButtonSurface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = size,
        backgroundColor = backgroundColor,
        borderColor = borderColor,
        withShadow = withShadow,
        shadowOffset = enclaveButtonShadowOffset(),
        icon = {
            Icon(
                painter = icon,
                contentDescription = contentDescription,
                tint = iconTint,
            )
        },
    )
}

@Composable
private fun EnclaveIconButtonSurface(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    size: Dp,
    backgroundColor: Color,
    borderColor: Color,
    withShadow: Boolean,
    shadowOffset: Dp,
    icon: @Composable () -> Unit,
) {
    val shadowColor = enclaveShadowColor()
    val interactionSource = remember { MutableInteractionSource() }
    val showShadow = withShadow && enabled
    val panelShape = EnclaveThemeAccessor.shapes.panel

    if (backgroundColor == Color.Transparent) {
        // Naked treatment (ENC-976): no surface, border, or shadow is drawn;
        // the caller's bar/row is the surface. Ripple stays bounded to the
        // panel shape so press feedback matches the boxed path.
        Box(
            modifier =
                modifier
                    .size(size)
                    .clip(panelShape)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(bounded = true),
                        enabled = enabled,
                        onClick = onClick,
                    )
                    .semantics { role = Role.Button },
            contentAlignment = Alignment.Center,
        ) {
            icon()
        }
        return
    }

    Box(modifier = modifier) {
        Box(
            modifier =
                Modifier
                    .then(
                        if (showShadow) {
                            Modifier.padding(end = shadowOffset, bottom = shadowOffset)
                        } else {
                            Modifier
                        },
                    ).size(size)
                    .semantics { role = Role.Button }
                    .enclaveSurfaceClipClickable(
                        shape = panelShape,
                        indication = ripple(bounded = true),
                        interactionSource = interactionSource,
                        enabled = enabled,
                        onClick = onClick,
                        backgroundColor = backgroundColor,
                        borderColor = borderColor,
                        withShadow = showShadow,
                        shadowColor = shadowColor,
                        shadowOffset = shadowOffset,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            icon()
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
