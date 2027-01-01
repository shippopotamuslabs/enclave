package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveWizardStepBar
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Flow-wide onboarding timeline (ENC-1376): the shared wizard step bar at
 * onboarding segment metrics, filled through [step]. Every FULL-flow step
 * renders this at the top of its padded column; the RESTORED flow renders
 * nothing.
 */
@Composable
internal fun OnboardingTimelineBar(
    step: OnboardingTimelineStep,
    modifier: Modifier = Modifier,
) {
    EnclaveWizardStepBar(
        filledCount = step.filledCount,
        totalSteps = OnboardingTimelineStep.TOTAL_STEPS,
        segmentHeight = ShippopotamusSpacing.s4,
        segmentSpacing = ShippopotamusSpacing.s8,
        verticalPadding = 0.dp,
        modifier = modifier,
    )
}
