package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Segmented step progress bar for wizard flows (ENC-793): [totalSteps]
 * segments, filled through [currentStep] in the accent color, promoted
 * from the profile builder where it was a private composable.
 *
 * [currentStep] is 0-based: segments 0..currentStep render filled. The
 * bar carries no horizontal padding; callers inset it (the profile
 * builder passes the screen horizontal padding in [modifier]).
 */
@Composable
fun EnclaveWizardStepBar(
    currentStep: Int,
    totalSteps: Int,
    modifier: Modifier = Modifier,
) {
    val primary = EnclaveThemeAccessor.colors.accent
    val dim = EnclaveThemeAccessor.colors.borderStrong
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        repeat(totalSteps) { step ->
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .height(6.dp)
                        .background(
                            color = if (step <= currentStep) primary else dim,
                            shape = EnclaveThemeAccessor.shapes.panel,
                        ),
            )
        }
    }
}
