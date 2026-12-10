package com.browntowndev.enclave.feature.settings.steps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.profile.AnalysisPass

@Composable
internal fun AnalysisProgressStep(
    currentPass: Int,
    totalPasses: Int,
    isComplete: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(vertical = 16.dp),
    ) {
        EnclaveSectionHeader(text = "Analysing your conversations")

        Spacer(Modifier.height(16.dp))

        if (errorMessage != null) {
            Text(
                text = "Analysis failed: $errorMessage",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.error,
            )
            Spacer(Modifier.height(24.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                EnclaveSecondaryButton(
                    text = "Back",
                    onClick = onBack,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.padding(horizontal = 4.dp))
                EnclavePrimaryButton(
                    text = "Retry",
                    onClick = onRetry,
                    modifier = Modifier.weight(1f),
                )
            }
        } else if (isComplete) {
            Text(
                text = "Analysis complete. Preparing your profile for review…",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        } else {
            val passName = AnalysisPass.fromIndex(currentPass - 1)?.displayName ?: "Preparing…"
            Text(
                text = "Pass $currentPass of $totalPasses: $passName",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Spacer(Modifier.height(12.dp))
            if (totalPasses > 0) {
                LinearProgressIndicator(
                    progress = { currentPass.toFloat() / totalPasses },
                    modifier = Modifier.fillMaxWidth(),
                    color = EnclaveThemeAccessor.colors.accent,
                    trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = EnclaveThemeAccessor.colors.accent,
                    trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "This may take several minutes. You can leave the app — analysis continues in the background.",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}
