package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Detail-screen back header on the canonical glazed app-bar chrome
 * (ENC-431): built on [EnclaveAppBarChrome], so under an
 * `EnclaveGlassHost` + Tonal family the bar glazes over content scrolling
 * beneath it (overlay seam in `EnclaveTabScaffold`), and without a host or
 * under Neo it renders the solid spec surfaceBase bar. Title and colors
 * come from the spec, never MaterialTheme.
 */
@Composable
fun EnclaveBackScreenHeader(
    title: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec = EnclaveThemeAccessor.spec
    EnclaveAppBarChrome(
        modifier = modifier,
        color = spec.colors.surfaceBase,
    ) {
        EnclaveIconButton(
            onClick = onBackClick,
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Go back",
        )
        Text(
            text = title,
            style = spec.typography.titleLarge,
            color = spec.colors.textPrimary,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
    }
}

@Suppress("UnusedPrivateMember")
@Preview(showBackground = true)
@Composable
private fun EnclaveBackScreenHeaderPreview() {
    EnclaveTheme {
        EnclaveBackScreenHeader(title = "Model Role Assignments", onBackClick = {})
    }
}
