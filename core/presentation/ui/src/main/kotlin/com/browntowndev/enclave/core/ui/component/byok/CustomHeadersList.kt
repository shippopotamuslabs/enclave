package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
fun CustomHeadersList(
    customHeaders: List<CustomHeaderUi>,
    onNavigateToCustomHeaders: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 8.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CustomHeadersPreview(customHeaders = customHeaders)
        CustomHeadersConfigureRow(onNavigateToCustomHeaders = onNavigateToCustomHeaders)
    }
}

@Composable
internal fun CustomHeadersPreview(customHeaders: List<CustomHeaderUi>) {
    if (customHeaders.isNotEmpty()) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceSunken,
                        borderColor = enclaveBorderColor(),
                    ).padding(12.dp),
        ) {
            customHeaders.take(3).forEach { header ->
                Text(
                    text = "${header.key}: ${header.value}",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            if (customHeaders.size > 3) {
                Text(
                    text = "... and ${customHeaders.size - 3} more",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
    }
}

@Composable
internal fun CustomHeadersConfigureRow(onNavigateToCustomHeaders: () -> Unit) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onNavigateToCustomHeaders)
                .padding(vertical = 12.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            modifier = Modifier.size(24.dp),
            imageVector = Icons.Default.Settings,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Configure",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.weight(1f))
        Icon(
            modifier = Modifier.size(24.dp),
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Preview(showBackground = true, name = "BYOK - Custom Headers List Only")
@Composable
fun PreviewByokCustomHeadersList() {
    EnclaveTheme {
        val headers =
            listOf(
                CustomHeaderUi("X-Custom-Header-1", "Value 1"),
                CustomHeaderUi("X-Custom-Header-2", "Value 2"),
                CustomHeaderUi("X-Custom-Header-3", "Value 3"),
                CustomHeaderUi("X-Custom-Header-4", "Value 4"),
            )
        Column(
            modifier =
                Modifier
                    .padding(16.dp)
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceBase,
                        borderColor = enclaveBorderColor(),
                    ),
        ) {
            CustomHeadersList(
                customHeaders = headers,
                onNavigateToCustomHeaders = {},
            )
        }
    }
}
