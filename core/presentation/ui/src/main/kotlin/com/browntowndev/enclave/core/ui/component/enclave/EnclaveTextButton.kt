package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.ShippopotamusComponentMetrics

/**
 * Borderless text action on the Material 3 [TextButton] primitive (ENC-1028
 * slice d): transparent container, rectangular shape (the former hand-rolled
 * clickable drew an unclipped rectangular ripple), 12dp/8dp content padding,
 * and [ShippopotamusComponentMetrics.minTouchTarget] baked in as the minimum
 * height in both variants, alongside the primitive's own 48dp minimum
 * interactive size. The label dims to 38% alpha when disabled. Button-role
 * semantics, focus, and hover/press state layers come from the primitive.
 * Use [EnclaveSecondaryButton] for a bordered, full-width action and
 * [EnclavePrimaryButton] for the primary CTA.
 */
@Composable
fun EnclaveTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    EnclaveTextButtonSurface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors =
            ButtonDefaults.textButtonColors(
                containerColor = Color.Transparent,
                contentColor = color,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = color.copy(alpha = 0.38f),
            ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * Content-lambda variant for labels composed of more than plain text
 * (e.g. a progress indicator beside the label). Content color stays the
 * ambient [LocalContentColor] captured at this call site, enabled and
 * disabled alike, so caller-provided tints render unchanged. Caller text
 * style is preserved: the ambient [LocalTextStyle] captured at this call
 * site replaces the [TextButton] `labelLarge` default via
 * [ProvideTextStyle], so bare caller `Text` keeps its call-site style.
 */
@Composable
fun EnclaveTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val ambientColor = LocalContentColor.current
    val ambientTextStyle = LocalTextStyle.current
    EnclaveTextButtonSurface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors =
            ButtonDefaults.textButtonColors(
                containerColor = Color.Transparent,
                contentColor = ambientColor,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = ambientColor,
            ),
    ) {
        ProvideTextStyle(ambientTextStyle) {
            content()
        }
    }
}

@Composable
private fun EnclaveTextButtonSurface(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    colors: ButtonColors,
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = ShippopotamusComponentMetrics.minTouchTarget),
        enabled = enabled,
        shape = RectangleShape,
        colors = colors,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        content = content,
    )
}

@Preview(showBackground = true)
@Composable
private fun EnclaveTextButtonTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveTextButton(text = "Cancel", onClick = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveTextButtonTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveTextButton(text = "Cancel", onClick = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveTextButtonNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveTextButton(text = "Cancel", onClick = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveTextButtonNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveTextButton(text = "Cancel", onClick = {})
    }
}
