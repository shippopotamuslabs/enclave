package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTokens
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Dense in-content icon action: message action rows, bubble actions, small
 * popup/overlay dismissals. Renders a small boxed tile (spec surface,
 * muted onSurfaceVariant tint) at tile size on the Material 3
 * [FilledIconButton] primitive (ENC-1062); the panel shape and caller
 * [backgroundColor]/[iconTint] pass through unchanged. The former
 * [borderColor] argument is retained for source compatibility — the Tonal
 * filled treatment is borderless, so it has no visual effect.
 *
 * This is NOT the bar icon button: never use it on a top bar, header, or list
 * row that follows the bar treatment — use [EnclaveIconButton] there. The two
 * components are deliberately different sizes and treatments for different
 * jobs (ENC-976); do not add a third variant or restyle call sites locally.
 */
// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-1062 (UnusedParameter): borderColor retained for call-site compatibility; the Tonal filled treatment is borderless, so the Material wrapper ignores it.
// ENC-1435 (LongParameterList): Material3 FilledIconButton parity (onClick/icon/size/colors); borderColor kept for source compatibility
@Suppress("LongParameterList", "UnusedParameter")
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
    EnclaveSecondaryIconButtonCore(
        params =
            EnclaveIconButtonCoreParams(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                size = size,
                backgroundColor = backgroundColor,
                iconTint = iconTint,
            ),        iconContent = {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
            )
        },
    )
}

/** Painter overload of [EnclaveSecondaryIconButton]; same contract. */
// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-1062 (UnusedParameter): borderColor retained for call-site compatibility; the Tonal filled treatment is borderless, so the Material wrapper ignores it.
// ENC-1435 (LongParameterList): Material3 FilledIconButton parity (onClick/icon/size/colors); borderColor kept for source compatibility
@Suppress("LongParameterList", "UnusedParameter")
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
    EnclaveSecondaryIconButtonCore(
        params =
            EnclaveIconButtonCoreParams(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                size = size,
                backgroundColor = backgroundColor,
                iconTint = iconTint,
            ),        iconContent = {
            Icon(
                painter = icon,
                contentDescription = contentDescription,
                tint = iconTint,
            )
        },
    )
}

private data class EnclaveIconButtonCoreParams(
    val onClick: () -> Unit,
    val modifier: Modifier,
    val enabled: Boolean,
    val size: Dp,
    val backgroundColor: Color?,
    val iconTint: Color,
)

@Composable
internal fun enclaveFilledIconButtonColors(
    containerColor: Color,
    contentColor: Color,
): IconButtonColors =
    IconButtonDefaults.filledIconButtonColors(
        containerColor = containerColor,
        contentColor = contentColor,
        disabledContainerColor = containerColor,
        disabledContentColor = contentColor,
    )

@Composable
private fun EnclaveSecondaryIconButtonCore(
    params: EnclaveIconButtonCoreParams,
    iconContent: @Composable () -> Unit,
) {
    FilledIconButton(
        onClick = params.onClick,
        modifier = params.modifier.size(params.size),
        enabled = params.enabled,
        shape = EnclaveThemeAccessor.shapes.panel,
        colors =
            enclaveFilledIconButtonColors(
                containerColor = requireNotNull(params.backgroundColor),
                contentColor = params.iconTint,
            ),
        content = iconContent,
    )
}

/**
 * The canonical bar icon button (ENC-976, Stratum parity): top app bars,
 * screen/sheet headers (back, close), list-row overflow icons, and composer
 * attach actions.
 *
 * Default treatment is NAKED: no container background, no border, no shadow —
 * the bar or row provides the surface, and the icon renders in the whitish
 * onSurface tint on the Material 3 [IconButton] primitive (ENC-1062).
 * Primary/filled color is reserved for active or selected states and for
 * filled emphasis elements (icon tiles, toggles, primary buttons); never pass
 * [androidx.compose.material3.ColorScheme.primary] as the resting tint here.
 *
 * A container is available only for the documented exceptions: pass a
 * non-null [backgroundColor] (where the button floats over scrolling
 * content, e.g. the scroll-to-bottom FAB, or sits on a media surface) and
 * the primitive renders its filled variant in that color. [backgroundColor]
 * is nullable precisely so naked is a stated contract, not a sentinel
 * value: null means no surface is drawn, and [borderColor] / [withShadow]
 * are container-only — they are ignored while [backgroundColor] is null,
 * and under the borderless, shadowless Tonal filled treatment they have no
 * visual effect in the container case either; both parameters are retained
 * for source compatibility. Call sites must not restyle the default
 * locally; a new resting treatment belongs in this component as a
 * documented variant.
 *
 * Not for: dense in-content actions (use [EnclaveSecondaryIconButton]),
 * composer trailing actions such as send/mic (use `StandardTrailingAction`,
 * the naked composer member of this family at the larger trailing-action
 * size), or labeled buttons (use the `Enclave*Button` text components).
 *
 * Text-field trailing icons (e.g. password visibility) ARE a supported use
 * at [EnclaveTokens.trailingActionSize] — best via
 * [EnclavePasswordVisibilityToggle] rather than calling this directly.
 */
// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-1062 (UnusedParameter): borderColor/withShadow retained for call-site compatibility; the Tonal treatment is borderless and shadowless, so the Material wrapper ignores them.
// ENC-1435 (LongParameterList): Material3 IconButton/FilledIconButton parity (onClick/icon/size/colors); legacy params kept for source compatibility
@Suppress("LongParameterList", "UnusedParameter")
@Composable
fun EnclaveIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = EnclaveTokens.iconButtonSize,
    backgroundColor: Color? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = enclaveBorderColor(),
    withShadow: Boolean = false,
) {
    EnclaveIconButtonCore(
        params =
            EnclaveIconButtonCoreParams(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                size = size,
                backgroundColor = backgroundColor,
                iconTint = iconTint,
            ),        iconContent = {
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
// ENC-1062 (UnusedParameter): borderColor/withShadow retained for call-site compatibility; the Tonal treatment is borderless and shadowless, so the Material wrapper ignores them.
// ENC-1435 (LongParameterList): Material3 IconButton/FilledIconButton parity (onClick/icon/size/colors); legacy params kept for source compatibility
@Suppress("LongParameterList", "UnusedParameter")
@Composable
fun EnclaveIconButton(
    onClick: () -> Unit,
    icon: Painter,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = EnclaveTokens.iconButtonSize,
    backgroundColor: Color? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = enclaveBorderColor(),
    withShadow: Boolean = false,
) {
    EnclaveIconButtonCore(
        params =
            EnclaveIconButtonCoreParams(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                size = size,
                backgroundColor = backgroundColor,
                iconTint = iconTint,
            ),        iconContent = {
            Icon(
                painter = icon,
                contentDescription = contentDescription,
                tint = iconTint,
            )
        },
    )
}

@Composable
private fun EnclaveIconButtonCore(
    params: EnclaveIconButtonCoreParams,
    iconContent: @Composable () -> Unit,
) {
    if (params.backgroundColor == null) {
        IconButton(
            onClick = params.onClick,
            modifier = params.modifier.size(params.size),
            enabled = params.enabled,
            colors =
                IconButtonDefaults.iconButtonColors(
                    contentColor = params.iconTint,
                    disabledContentColor = params.iconTint,
                ),
            content = iconContent,
        )
    } else {
        FilledIconButton(
            onClick = params.onClick,
            modifier = params.modifier.size(params.size),
            enabled = params.enabled,
            shape = EnclaveThemeAccessor.shapes.panel,
            colors =
                enclaveFilledIconButtonColors(
                    containerColor = params.backgroundColor,
                    contentColor = params.iconTint,
                ),
            content = iconContent,
        )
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
