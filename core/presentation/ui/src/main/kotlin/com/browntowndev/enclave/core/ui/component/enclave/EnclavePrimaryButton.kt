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
 * [ButtonDefaults.buttonColors] (the `surfaceVariant`/`onSurfaceVariant`
 * pair renders while disabled), the former 52dp minimum height and
 * 16dp/14dp content padding, and the primitive's state layers in place of
 * the press morph. [withShadow] is retained for source compatibility; the
 * Tonal filled treatment draws no border or hard shadow, so it has no
 * visual effect.
 */
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-1062 (UnusedParameter): withShadow retained for call-site compatibility; the Tonal filled treatment draws no shadow, so the Material wrapper ignores it.
@Suppress("LongParameterList", "UnusedParameter")
@Composable
fun EnclavePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    backgroundColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    withShadow: Boolean? = null,
) {
    val actualContent = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant
    EnclavePrimaryButtonSurface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        backgroundColor = backgroundColor,
        contentColor = contentColor,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = actualContent,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = actualContent,
        )
    }
}

/**
 * Painter-icon variant for drawable-resource marks (e.g. brand glyphs) that
 * have no [ImageVector] form. The painter is tinted with the content color,
 * so a monochrome vector drawable renders in the button foreground color.
 */
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-1062 (UnusedParameter): withShadow retained for call-site compatibility; the Tonal filled treatment draws no shadow, so the Material wrapper ignores it.
@Suppress("LongParameterList", "UnusedParameter")
@Composable
fun EnclavePrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    painter: Painter,
    backgroundColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    withShadow: Boolean? = null,
    modifier: Modifier = Modifier,
) {
    val actualContent = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant
    EnclavePrimaryButtonSurface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        backgroundColor = backgroundColor,
        contentColor = contentColor,
    ) {
        Icon(
            painter = painter,
            contentDescription = null,
            tint = actualContent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = actualContent,
        )
    }
}

// ENC-943 (LongParameterList, 6 params): shared Material contract for both icon variants.; grouping rejected: a holder would scatter the contract both variants must unpack.
@Suppress("LongParameterList")
@Composable
private fun EnclavePrimaryButtonSurface(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    backgroundColor: Color,
    contentColor: Color,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
        enabled = enabled,
        shape = EnclaveThemeAccessor.shapes.pillShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = backgroundColor,
                contentColor = contentColor,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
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
