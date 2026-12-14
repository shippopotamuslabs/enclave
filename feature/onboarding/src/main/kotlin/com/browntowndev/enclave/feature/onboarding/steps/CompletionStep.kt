@file:Suppress("MagicNumber")

package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

// ENC-782: the uppercase heading letter-spacing is off-scale (heading tokens carry 0.sp); preserve-mode, suppressed here only.
@Suppress("ForbiddenRawTypographyAndShapeLiteralsInFeatures")
@Composable
fun CompletionStep(
    isSaving: Boolean,
    saveError: String?,
    onCompleteOnboarding: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "YOU'RE ALL SET!",
                style =
                    EnclaveThemeAccessor.spec.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp,
                    ),
                color = EnclaveThemeAccessor.colors.accent,
            )
            Spacer(modifier = Modifier.height(16.dp))

            EnclavePanel(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                ) {
                    Text(
                        text = "Enclave is Ready",
                        style = EnclaveThemeAccessor.spec.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = EnclaveThemeAccessor.colors.textPrimary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Tap below to complete configuration and start chatting privately.",
                        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }

            saveError?.let {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = it,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.error,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        // Bottom Navigation Bar
        if (isSaving) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                EnclaveCircularProgressIndicator()
            }
        } else {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EnclaveSecondaryButton(
                    text = "BACK",
                    onClick = onPrevious,
                    modifier = Modifier.weight(1f),
                )
                EnclavePrimaryButton(
                    text = "START CHATTING",
                    onClick = onCompleteOnboarding,
                    modifier = Modifier.weight(1.5f),
                )
            }
        }
    }
}

@Preview(name = "CompletionStep — Light", showBackground = true)
@Composable
internal fun CompletionStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        CompletionStep(
            isSaving = false,
            saveError = null,
            onCompleteOnboarding = {},
            onPrevious = {},
        )
    }
}

@Preview(name = "CompletionStep — Dark", showBackground = true)
@Composable
internal fun CompletionStepDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        CompletionStep(
            isSaving = false,
            saveError = "An error occurred",
            onCompleteOnboarding = {},
            onPrevious = {},
        )
    }
}
