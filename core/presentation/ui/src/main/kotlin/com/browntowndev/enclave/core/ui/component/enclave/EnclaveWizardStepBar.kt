package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Segmented step progress bar for wizard flows (ENC-793): [totalSteps]
 * segments, the first [filledCount] filled in the accent color. ENC-1376
 * replaced the former 0-based inclusive currentStep API with the direct
 * filled count (0 filled is a real state: the onboarding welcome step),
 * added segment metric parameters (defaults preserve the profile-builder
 * render exactly), and progress semantics naming the step position for
 * assistive tech. The bar carries no horizontal padding; callers inset
 * it (the profile builder passes the screen horizontal padding in
 * [modifier]).
 */
// ENC-1376 (LongParameterList): filled/total plus the segment metric
// knobs mirror the segment sizing contract; grouping rejected — callers
// pass two or three metrics, never a metrics holder.
@Suppress("LongParameterList")
@Composable
fun EnclaveWizardStepBar(
    filledCount: Int,
    totalSteps: Int,
    segmentHeight: Dp = 6.dp,
    segmentSpacing: Dp = ShippopotamusSpacing.s4,
    verticalPadding: Dp = ShippopotamusSpacing.s12,
    modifier: Modifier = Modifier,
) {
    val primary = EnclaveThemeAccessor.colors.accent
    val dim = EnclaveThemeAccessor.colors.borderStrong
    val filled = filledCount.coerceIn(0, totalSteps)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = verticalPadding)
                .semantics {
                    contentDescription = "Step $filled of $totalSteps"
                    progressBarRangeInfo =
                        ProgressBarRangeInfo(
                            current = filled.toFloat(),
                            range = 0f..totalSteps.toFloat(),
                        )
                },
        horizontalArrangement = Arrangement.spacedBy(segmentSpacing),
    ) {
        repeat(totalSteps) { step ->
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .height(segmentHeight)
                        .background(
                            color = if (step < filled) primary else dim,
                            shape = EnclaveThemeAccessor.shapes.panel,
                        ),
            )
        }
    }
}

@Preview(name = "EnclaveWizardStepBar — Light", showBackground = true)
@Composable
private fun EnclaveWizardStepBarLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveWizardStepBarPreviewColumn()
    }
}

@Preview(name = "EnclaveWizardStepBar — Dark", showBackground = true)
@Composable
private fun EnclaveWizardStepBarDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveWizardStepBarPreviewColumn()
    }
}

@Composable
private fun EnclaveWizardStepBarPreviewColumn() {
    Column {
        listOf(0, 1, 2, 4).forEach { filled ->
            EnclaveWizardStepBar(filledCount = filled, totalSteps = 4)
        }
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        // Onboarding metrics (ENC-1376): thinner segments, wider gaps.
        EnclaveWizardStepBar(
            filledCount = 3,
            totalSteps = 4,
            segmentHeight = ShippopotamusSpacing.s4,
            segmentSpacing = ShippopotamusSpacing.s8,
            verticalPadding = 0.dp,
        )
    }
}
