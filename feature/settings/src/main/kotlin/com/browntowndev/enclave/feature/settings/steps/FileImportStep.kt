package com.browntowndev.enclave.feature.settings.steps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.settings.bodyMedium
import com.browntowndev.enclave.feature.settings.bodySmall
import com.browntowndev.enclave.feature.settings.labelMedium

@Composable
internal fun FileImportStep(
    selectedFileNames: List<String>,
    errorMessage: String?,
    onPickFiles: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    canProceed: Boolean,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(16.dp),
    ) {
        EnclaveSectionHeader(text = "Import conversation exports")
        Text(
            "Select your exported .zip file(s) from OpenAI, Anthropic, Google, or xAI. " +
                "Data stays on your device — only API calls leave it.",
        )
        Spacer(Modifier.height(12.dp))

        EnclaveSecondaryButton(
            text = if (selectedFileNames.isEmpty()) "Pick zip file(s)" else "Change files",
            onClick = onPickFiles,
            modifier = Modifier.fillMaxWidth(),
        )

        if (errorMessage != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = errorMessage,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.error,
                fontWeight = FontWeight.Medium,
            )
        }

        if (selectedFileNames.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Selected files:",
                style = EnclaveThemeAccessor.spec.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(selectedFileNames) { name ->
                    Text(
                        text = "• ${name.substringAfterLast('/').substringAfterLast(':')}",
                        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        Spacer(Modifier.height(16.dp))
        Row {
            EnclaveSecondaryButton(text = "Back", onClick = onBack, modifier = Modifier.weight(1f))
            Spacer(Modifier.padding(4.dp))
            EnclavePrimaryButton(
                text = "Continue",
                onClick = onNext,
                enabled = canProceed,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
