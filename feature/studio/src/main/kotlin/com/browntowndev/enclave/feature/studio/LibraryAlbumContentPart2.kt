package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun DownloadingTile(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier.background(EnclaveThemeAccessor.colors.surfaceSunken.copy(alpha = 0.4f)),
        contentAlignment = Alignment.Center,
    ) {
        EnclaveCircularProgressIndicator(
            modifier = Modifier.size(28.dp),
            strokeWidth = 2.5.dp,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}
