package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/** Exact label for the all-providers-down status chip (ENC-1077). */
internal const val PROVIDERS_DOWN_LABEL = "Providers Down"

/**
 * Small rectangular chip in the theme error color (ENC-1077). Callers
 * render it only when the merged catalog reports every endpoint down;
 * unknown status shows no chip.
 */
@Composable
fun ProvidersDownChip(modifier: Modifier = Modifier) {
    EnclaveBadge(
        label = PROVIDERS_DOWN_LABEL,
        modifier = modifier,
        containerColor = EnclaveThemeAccessor.colors.error,
        contentColor = EnclaveThemeAccessor.colors.onError,
    )
}

@Preview(showBackground = true, name = "Providers Down Chip")
@Composable
private fun PreviewProvidersDownChip() {
    EnclaveTheme { ProvidersDownChip() }
}
