package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Canonical horizontal divider (ENC-779): defaults match the Material
 * divider the raw feature call sites shipped (1.dp, `outlineVariant`);
 * call sites with their own spec values (thickness, color) pass them
 * explicitly so rendering is unchanged. [EnclaveGroupDivider] is the
 * pre-composed settings-group variant built on this primitive.
 */
@Composable
fun EnclaveDivider(
    modifier: Modifier = Modifier,
    thickness: Dp = 1.dp,
    color: Color = MaterialTheme.colorScheme.outlineVariant,
) {
    HorizontalDivider(
        modifier = modifier,
        thickness = thickness,
        color = color,
    )
}

/**
 * Settings-group divider: an [EnclaveDivider] with the group's built-in
 * horizontal inset, so grouped rows separate without each call site
 * repeating the padding or the divider defaults.
 */
@Composable
fun EnclaveGroupDivider(modifier: Modifier = Modifier) {
    EnclaveDivider(
        modifier = modifier.padding(horizontal = 16.dp),
    )
}

@Preview(showBackground = true)
@Composable
private fun EnclaveDividerTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveDivider()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveDividerTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveDivider()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveDividerNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveDivider()
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveDividerNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveDivider()
    }
}
