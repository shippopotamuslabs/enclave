package com.browntowndev.enclave.feature.settings.steps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun FileImportStep(fileImportStepArgs: FileImportStepArgs) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(vertical = 16.dp),
    ) {
        EnclaveSectionHeader(text = "Import conversation exports")
        Text(
            text =
                "Select your exported .zip file(s) from OpenAI, Anthropic, Google, or xAI. " +
                    "Data stays on your device — only API calls leave it.",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(Modifier.height(12.dp))

        EnclaveSecondaryButton(
            text = if (fileImportStepArgs.selectedFileNames.isEmpty()) "Pick zip file(s)" else "Change files",
            onClick = fileImportStepArgs.onPickFiles,
            modifier = Modifier.fillMaxWidth(),
        )

        FileImportError(errorMessage = fileImportStepArgs.errorMessage)

        if (fileImportStepArgs.selectedFileNames.isNotEmpty()) {
            FileImportSelectedFiles(selectedFileNames = fileImportStepArgs.selectedFileNames)
        } else {
            Spacer(Modifier.weight(1f))
        }

        Spacer(Modifier.height(16.dp))
        FileImportBottomBar(
            onBack =
                fileImportStepArgs.onBack,
            onNext = fileImportStepArgs.onNext,
            canProceed = fileImportStepArgs.canProceed,
        )
    }
}

@Composable
private fun FileImportError(errorMessage: String?) {
    if (errorMessage != null) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = errorMessage,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.error,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.FileImportSelectedFiles(selectedFileNames: List<String>) {
    Spacer(Modifier.height(12.dp))
    Text(
        text = "Selected files:",
        style = EnclaveThemeAccessor.spec.typography.labelMedium,
        color = EnclaveThemeAccessor.colors.textPrimary,
        fontWeight = FontWeight.Bold,
    )
    LazyColumn(modifier = Modifier.weight(1f)) {
        itemsIndexed(
            items = selectedFileNames,
            key = { index, name -> "$index-$name" },
            contentType = { _, _ -> "imported_file_name" },
        ) { _, name ->
            Text(
                text = "• ${name.substringAfterLast('/').substringAfterLast(':')}",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun FileImportBottomBar(
    onBack: () -> Unit,
    onNext: () -> Unit,
    canProceed: Boolean,
) {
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
