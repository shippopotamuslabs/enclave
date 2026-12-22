package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens

/**
 * Shared password-visibility trailing toggle for text fields: renders
 * [EnclaveIconButton] with the visibility icon for the current [visible]
 * state. The size is the canonical [EnclaveNeoTokens.trailingActionSize]
 * token, so do not pass a literal size at call sites.
 */
@Composable
fun EnclavePasswordVisibilityToggle(
    visible: Boolean,
    onToggle: () -> Unit,
    contentDescription: String,
    enabled: Boolean = true,
) {
    EnclaveIconButton(
        onClick = onToggle,
        icon = if (visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
        contentDescription = contentDescription,
        enabled = enabled,
        size = EnclaveNeoTokens.trailingActionSize,
    )
}
