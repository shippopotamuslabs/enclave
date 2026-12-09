package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Shared Button Shape Gospel press-morph plumbing (ENC-137, UI_DESIGN_SPEC §8.6):
 * one pressed-state interaction source plus the animated corner and scale both
 * shipped buttons read. Corners/scale come from the active spec
 * (`EnclaveThemeAccessor.shapes`): Tonal morphs pill (100.dp) → 12.dp at 0.96
 * scale; Neo's corners are equal and its scale is 1.0f, so Neo renders
 * pixel-identical to the pre-morph buttons.
 */
internal class EnclaveButtonPressState(
    val interactionSource: MutableInteractionSource,
    val corner: Dp,
    val scale: Float,
)

@Composable
internal fun rememberEnclaveButtonPressState(): EnclaveButtonPressState {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val shapes = EnclaveThemeAccessor.shapes
    val corner by animateDpAsState(
        targetValue = if (pressed) shapes.pressedButtonCorner else shapes.buttonCorner,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "enclaveButtonCorner",
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) shapes.buttonPressScale else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "enclaveButtonPressScale",
    )
    return EnclaveButtonPressState(
        interactionSource = interactionSource,
        corner = corner,
        scale = scale,
    )
}
