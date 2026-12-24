package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
        backgroundColor = if (enabled) backgroundColor else MaterialTheme.colorScheme.surfaceVariant,
        withShadow = withShadow ?: enabled,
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
@Suppress("LongParameterList")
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
        backgroundColor = if (enabled) backgroundColor else MaterialTheme.colorScheme.surfaceVariant,
        withShadow = withShadow ?: enabled,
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

// ENC-943 (LongParameterList, 6 params): shared press/surface contract for both icon variants.; grouping rejected: a holder would scatter the contract both variants must unpack.
@Suppress("LongParameterList")
@Composable
private fun EnclavePrimaryButtonSurface(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    backgroundColor: Color,
    withShadow: Boolean,
    content: @Composable RowScope.() -> Unit,
) {
    val borderColor = enclaveBorderColor()
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .enclaveButtonPress(
                    enclaveButtonPressArgs = EnclaveButtonPressArgs(
                        press = rememberEnclaveButtonPressState(),
                        backgroundColor = backgroundColor,
                        borderColor = borderColor,
                        withShadow = withShadow,
                        shadowColor = enclaveShadowColor(),
                        shadowOffset = enclaveButtonShadowOffset(),
                        enabled = enabled,
                        onClick = onClick,
                    ),
                ).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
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
