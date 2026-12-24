package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Shared row detail-lines treatment (ENC-1077): renders each non-empty
 * line as muted bodySmall text inside the caller's column, so spacing
 * stays owned by the surrounding layout. Call sites compose the lines.
 */
@Composable
internal fun ModelDetailLines(lines: List<String>) {
    lines
        .filter { it.isNotEmpty() }
        .forEach { line ->
            Text(
                text = line,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
}
