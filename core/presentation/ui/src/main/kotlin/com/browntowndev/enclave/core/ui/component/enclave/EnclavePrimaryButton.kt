package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Primary CTA on the Material 3 [Button] primitive (ENC-1062): spec pill
 * shape, caller [backgroundColor]/[contentColor] fed through
 * [ButtonDefaults.buttonColors] (while disabled, the accent container at
 * reduced alpha under an ink label renders: ENC-1167; custom-color callers
 * can override the disabled label via [disabledContentColor], which defaults
 * to the ink label), the former 52dp minimum height and
 * 16dp/14dp content padding, and the primitive's state layers in place of
 * the press morph. [withShadow] is retained for source compatibility; the
 * Tonal filled treatment draws no border or hard shadow, so it has no
 * visual effect.
 */
// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-1062 (UnusedParameter): withShadow retained for call-site compatibility; the Tonal filled treatment draws no shadow, so the Material wrapper ignores it.
// ENC-1435 (LongParameterList): Material3 Button parity (text/onClick/enabled/colors) shared by both icon variants
@Suppress("LongParameterList", "UnusedParameter")
@Composable
fun EnclavePrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    backgroundColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    disabledContentColor: Color =
        EnclaveThemeAccessor.colors.textPrimary.copy(alpha = PRIMARY_BUTTON_DISABLED_CONTENT_ALPHA),
    withShadow: Boolean? = null,
    modifier: Modifier = Modifier,
) {
    EnclavePrimaryButtonSurface(
        params =
            EnclavePrimaryButtonSurfaceParams(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                backgroundColor = backgroundColor,
                contentColor = contentColor,
                disabledContentColor = disabledContentColor,
            ),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * Painter-icon variant for drawable-resource marks (e.g. brand glyphs) that
 * have no [ImageVector] form. The painter is tinted with the content color,
 * so a monochrome vector drawable renders in the button foreground color.
 * Custom-color callers can override the disabled label via
 * [disabledContentColor], which defaults to the ink label.
 */
// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-1062 (UnusedParameter): withShadow retained for call-site compatibility; the Tonal filled treatment draws no shadow, so the Material wrapper ignores it.
// ENC-1435 (LongParameterList): Material3 Button parity (text/onClick/enabled/colors) shared by both icon variants
@Suppress("LongParameterList", "UnusedParameter")
@Composable
fun EnclavePrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    painter: Painter,
    backgroundColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    disabledContentColor: Color =
        EnclaveThemeAccessor.colors.textPrimary.copy(alpha = PRIMARY_BUTTON_DISABLED_CONTENT_ALPHA),
    withShadow: Boolean? = null,
    modifier: Modifier = Modifier,
) {
    EnclavePrimaryButtonSurface(
        params =
            EnclavePrimaryButtonSurfaceParams(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                backgroundColor = backgroundColor,
                contentColor = contentColor,
                disabledContentColor = disabledContentColor,
            ),
    ) {
        Icon(
            painter = painter,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

// ENC-1167: disabled alphas, pinned by EnclaveThemeSpecTest (final
// composites over surfaceBase must stay >= 3:1 in Light and Dark).
internal const val PRIMARY_BUTTON_DISABLED_CONTAINER_ALPHA = 0.38f
internal const val PRIMARY_BUTTON_DISABLED_CONTENT_ALPHA = 0.72f

private data class EnclavePrimaryButtonSurfaceParams(
    val onClick: () -> Unit,
    val modifier: Modifier,
    val enabled: Boolean,
    val backgroundColor: Color,
    val contentColor: Color,
    val disabledContentColor: Color,
)

@Composable
private fun EnclavePrimaryButtonSurface(
    params: EnclavePrimaryButtonSurfaceParams,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = params.onClick,
        modifier =
            params.modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
        enabled = params.enabled,
        shape = EnclaveThemeAccessor.shapes.pillShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = params.backgroundColor,
                contentColor = params.contentColor,
                // ENC-1167: disabled reads as a faded accent button, not flat
                // gray. The container keeps the accent at 0.38 alpha, but the
                // label uses the opposite-polarity ink (textPrimary, the
                // onSurface role) at 0.72 alpha: final composites over
                // surfaceBase are Light #47485C on #B7B8F2 (4.77:1) and Dark
                // #BABBCB on #36386B (5.71:1), above the 3:1 floor. The old
                // onPrimary-at-0.62 pair reached only 1.50:1 in both modes.
                disabledContainerColor =
                    params.backgroundColor.copy(alpha = PRIMARY_BUTTON_DISABLED_CONTAINER_ALPHA),
                disabledContentColor = params.disabledContentColor,
            ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        content = content,
    )
}

@Preview(showBackground = true)
@Composable
private fun EnclavePrimaryButtonPreview() {
    EnclaveTheme {
        EnclavePrimaryButton(
            text = "Add Provider",
            onClick = {},
            icon = Icons.Default.Add,
        )
    }
}
