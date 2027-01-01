package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusComponentMetrics
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Shared onboarding footer bar (ENC-1456): quiet muted Back text on the
 * left and, when [forwardAction] is present, the filled accent pill as
 * the only filled forward action on the right (media/paywall hierarchy).
 * A null [forwardAction] renders Back alone, as the signed-out sign-in
 * step does.
 */
@Composable
internal fun OnboardingStepBottomBar(
    onPrevious: () -> Unit,
    forwardAction: OnboardingForwardAction?,
    previousEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(top = ShippopotamusSpacing.s16),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        EnclaveTextButton(
            text = "Back",
            onClick = onPrevious,
            enabled = previousEnabled,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        forwardAction?.let { action ->
            // The width rides a Box because the primary button fills its parent.
            Box(modifier = Modifier.width(ShippopotamusComponentMetrics.buttonWidthLarge)) {
                EnclavePrimaryButton(
                    text = action.text,
                    onClick = action.onClick,
                    enabled = action.enabled,
                    modifier = Modifier.height(ShippopotamusComponentMetrics.buttonHeightLarge),
                )
            }
        }
    }
}
