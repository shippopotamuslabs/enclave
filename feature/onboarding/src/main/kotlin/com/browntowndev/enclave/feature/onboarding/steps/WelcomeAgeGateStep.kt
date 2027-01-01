package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCheckbox
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveGroupDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.sheet.TosBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.onboarding.OnboardingViewModel

data class WelcomeToggleStates(
    val ageConfirmed: Boolean,
    val onAgeConfirmedChange: (Boolean) -> Unit,
    val automaticErrorTrackingEnabled: Boolean,
    val onAutomaticErrorTrackingChange: (Boolean) -> Unit,
    val tosReviewed: Boolean,
    val onTosReviewedChange: (Boolean) -> Unit,
    val tosAccepted: Boolean,
    val onTosAcceptedChange: (Boolean) -> Unit,
)

data class WelcomeStepFooter(
    val onNext: () -> Unit,
    val isSaving: Boolean = false,
    val saveError: String? = null,
    val continueButtonText: String = "CONTINUE",
)

@Composable
fun WelcomeAgeGateStep(
    toggles: WelcomeToggleStates,
    footer: WelcomeStepFooter,
    // ENC-1376: FULL welcome heads the timeline with none filled; the
    // RESTORED single-page flow passes no step and shows no bar.
    timelineStep: OnboardingTimelineStep? = OnboardingTimelineStep.WELCOME,
    modifier: Modifier = Modifier,
) {
    var showTosBottomSheet by remember { mutableStateOf(false) }

    if (showTosBottomSheet) {
        TosBottomSheet(onDismiss = { showTosBottomSheet = false })
    }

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
            timelineStep?.let { OnboardingTimelineBar(it) }
            Spacer(modifier = Modifier.height(48.dp))

            EnclavePanel(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                ) {
                    WelcomeAgeGateHeader()

                    WelcomeAgeGateSection(
                        checked = toggles.ageConfirmed,
                        onCheckedChange = toggles.onAgeConfirmedChange,
                    )

                    WelcomeTrackingSection(
                        checked = toggles.automaticErrorTrackingEnabled,
                        onCheckedChange = toggles.onAutomaticErrorTrackingChange,
                    )

                    WelcomeTosSection(
                        tosReviewed = toggles.tosReviewed,
                        tosAccepted = toggles.tosAccepted,
                        onTosAcceptedChange = toggles.onTosAcceptedChange,
                        onReviewTos = {
                            showTosBottomSheet = true
                            toggles.onTosReviewedChange(true)
                        },
                    )
                }
            }

            WelcomeSaveError(saveError = footer.saveError)
        }

        WelcomeBottomAction(
            isSaving = footer.isSaving,
            continueButtonText = footer.continueButtonText,
            onNext = footer.onNext,
            enabled = toggles.ageConfirmed && toggles.tosAccepted,
        )
    }
}

@Composable
private fun WelcomeAgeGateHeader() {
    Text(
        text = "WELCOME TO ENCLAVE",
        style =
            EnclaveThemeAccessor.spec.typography.headlineMedium.copy(
                fontWeight = FontWeight.Black,
                letterSpacing = EnclaveThemeAccessor.spec.typography.onboardingHeadingLetterSpacing,
            ),
        color = EnclaveThemeAccessor.colors.accent,
    )
    Spacer(modifier = Modifier.height(12.dp))
    Text(
        text = "Your models. Your keys. Your vault.",
        style =
            EnclaveThemeAccessor.spec.typography.bodyLarge.copy(
                fontWeight = FontWeight.Medium,
            ),
        color = EnclaveThemeAccessor.colors.textPrimary,
    )
}

@Composable
private fun WelcomeAgeGateSection(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Spacer(modifier = Modifier.height(24.dp))
    EnclaveGroupDivider(modifier = Modifier.padding(horizontal = 0.dp))
    Spacer(modifier = Modifier.height(24.dp))
    AgeGateCheckboxRow(
        ageGateCheckboxRowArgs =
            AgeGateCheckboxRowArgs(
                checked = checked,
                onCheckedChange = onCheckedChange,
                label = "I confirm I am 18 or older",
                contentDescription = OnboardingViewModel.AGE_GATE_CONTENT_DESCRIPTION,
            ),
    )
}

@Composable
private fun WelcomeTrackingSection(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Spacer(modifier = Modifier.height(16.dp))
    AgeGateCheckboxRow(
        ageGateCheckboxRowArgs =
            AgeGateCheckboxRowArgs(
                checked = checked,
                onCheckedChange = onCheckedChange,
                label = "Allow automatic error and crash reporting",
                contentDescription = OnboardingViewModel.AUTOMATIC_ERROR_TRACKING_CONTENT_DESCRIPTION,
            ),
    )
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text =
            "Optional. When enabled, Enclave may send error diagnostics to help " +
                "improve stability. Your chat content stays encrypted on device.",
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
}

@Composable
private fun WelcomeTosSection(
    tosReviewed: Boolean,
    tosAccepted: Boolean,
    onTosAcceptedChange: (Boolean) -> Unit,
    onReviewTos: () -> Unit,
) {
    Spacer(modifier = Modifier.height(24.dp))
    EnclaveGroupDivider(modifier = Modifier.padding(horizontal = 0.dp))
    Spacer(modifier = Modifier.height(24.dp))
    EnclaveSecondaryButton(
        text = "REVIEW TERMS OF SERVICE",
        onClick = onReviewTos,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(modifier = Modifier.height(16.dp))
    AgeGateCheckboxRow(
        ageGateCheckboxRowArgs =
            AgeGateCheckboxRowArgs(
                checked = tosAccepted,
                onCheckedChange = onTosAcceptedChange,
                label = "I agree to the Terms of Service",
                contentDescription = "TOS Gate Checkbox",
                enabled = tosReviewed,
            ),
    )
    if (!tosReviewed) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Please review the Terms of Service to enable agreement.",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted.copy(alpha = 0.7f),
            modifier = Modifier.padding(start = 48.dp),
        )
    }
}

@Composable
private fun WelcomeSaveError(saveError: String?) {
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

@Composable
private fun WelcomeBottomAction(
    isSaving: Boolean,
    continueButtonText: String,
    onNext: () -> Unit,
    enabled: Boolean,
) {
    if (isSaving) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            EnclaveCircularProgressIndicator()
        }
    } else {
        EnclavePrimaryButton(
            text = continueButtonText,
            onClick = onNext,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private data class AgeGateCheckboxRowArgs(
    val checked: Boolean,
    val onCheckedChange: (Boolean) -> Unit,
    val label: String,
    val contentDescription: String,
    val enabled: Boolean = true,
)

@Composable
private fun AgeGateCheckboxRow(
    ageGateCheckboxRowArgs: AgeGateCheckboxRowArgs,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .toggleable(
                    value = ageGateCheckboxRowArgs.checked,
                    enabled = ageGateCheckboxRowArgs.enabled,
                    role = Role.Checkbox,
                    onValueChange = ageGateCheckboxRowArgs.onCheckedChange,
                ).semantics {
                    this.contentDescription = ageGateCheckboxRowArgs.contentDescription
                },
    ) {
        EnclaveCheckbox(
            checked = ageGateCheckboxRowArgs.checked,
            onCheckedChange = null,
            enabled = ageGateCheckboxRowArgs.enabled,
            uncheckedColor = EnclaveThemeAccessor.colors.borderSubtle,
            checkmarkColor = null,
            modifier = Modifier.clearAndSetSemantics {},
        )
        Text(
            text = ageGateCheckboxRowArgs.label,
            style =
                EnclaveThemeAccessor.spec.typography.bodyLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                ),
            color =
                if (ageGateCheckboxRowArgs.enabled) {
                    EnclaveThemeAccessor.colors.textPrimary
                } else {
                    EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.38f)
                },
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Preview(name = "WelcomeAgeGateStep — Light", showBackground = true)
@Composable
internal fun WelcomeAgeGateStepLightPreview() {
    EnclaveTheme(darkTheme = false) {
        WelcomeAgeGateStep(
            toggles =
                WelcomeToggleStates(
                    ageConfirmed = false,
                    onAgeConfirmedChange = {},
                    automaticErrorTrackingEnabled = false,
                    onAutomaticErrorTrackingChange = {},
                    tosReviewed = false,
                    onTosReviewedChange = {},
                    tosAccepted = false,
                    onTosAcceptedChange = {},
                ),
            footer =
                WelcomeStepFooter(
                    onNext = {},
                ),
        )
    }
}

@Preview(name = "WelcomeAgeGateStep — Dark", showBackground = true)
@Composable
internal fun WelcomeAgeGateStepDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        WelcomeAgeGateStep(
            toggles =
                WelcomeToggleStates(
                    ageConfirmed = true,
                    onAgeConfirmedChange = {},
                    automaticErrorTrackingEnabled = true,
                    onAutomaticErrorTrackingChange = {},
                    tosReviewed = true,
                    onTosReviewedChange = {},
                    tosAccepted = true,
                    onTosAcceptedChange = {},
                ),
            footer =
                WelcomeStepFooter(
                    onNext = {},
                ),
        )
    }
}
