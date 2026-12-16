package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveThemeChip

@Composable
fun ThemeOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveThemeChip(
        text = text,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
    )
}
