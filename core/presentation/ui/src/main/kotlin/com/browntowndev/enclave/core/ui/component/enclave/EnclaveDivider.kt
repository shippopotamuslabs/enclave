package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * Canonical horizontal divider (ENC-779): defaults match the Material
 * divider the raw feature call sites shipped (1.dp, `outlineVariant`);
 * call sites with their own spec values (thickness, color) pass them
 * explicitly so rendering is unchanged. [EnclaveGroupDivider] remains the
 * pre-composed settings-group variant.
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

@Preview(showBackground = true)
@Composable
private fun EnclaveDividerPreview() {
    EnclaveTheme {
        EnclaveDivider()
    }
}
