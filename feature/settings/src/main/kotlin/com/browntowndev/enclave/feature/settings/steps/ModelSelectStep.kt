package com.browntowndev.enclave.feature.settings.steps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.settings.ConfiguredModelUi

@Composable
internal fun ModelSelectStep(
    models: List<ConfiguredModelUi>,
    selectedConfigId: String?,
    onModelSelected: (String) -> Unit,
    onNext: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(vertical = 16.dp),
    ) {
        EnclaveSectionHeader(text = "Select analysis model")
        Text(
            text = "Choose one of your configured API models. This model will run all four analysis passes.",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(Modifier.height(12.dp))

        if (models.isEmpty()) {
            Text(
                text = "No API models configured. Go to Settings → Models to add one.",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(models, key = { it.id }, contentType = { "model_select_config" }) { config ->
                    val isSelected = config.id == selectedConfigId
                    EnclaveSelectionCard(
                        title = config.displayName.ifBlank { config.modelId },
                        subtitle = config.modelId.takeIf { config.displayName.isNotBlank() },
                        isSelected = isSelected,
                        onClick = { onModelSelected(config.id) },
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        EnclavePrimaryButton(
            text = "Continue",
            onClick = onNext,
            enabled = selectedConfigId != null,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
