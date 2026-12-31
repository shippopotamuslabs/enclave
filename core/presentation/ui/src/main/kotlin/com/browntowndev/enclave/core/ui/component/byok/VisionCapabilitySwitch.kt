package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
fun VisionCapabilitySwitch(
    discoveredVisionCapability: Boolean?,
    config: ApiModelConfigUi,
    onConfigChange: (ApiModelConfigUi) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Vision Enabled",
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text =
                    when (discoveredVisionCapability) {
                        true -> "This model reports image input support, so vision is enabled automatically."
                        false -> "This model reports text-only input, so vision is disabled automatically."
                        null -> "Turn this on when the selected model can accept image input."
                    },
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = discoveredVisionCapability ?: config.isMultimodal,
            onCheckedChange = { onConfigChange(config.copy(isMultimodal = it)) },
            enabled = discoveredVisionCapability == null,
        )
    }
}
