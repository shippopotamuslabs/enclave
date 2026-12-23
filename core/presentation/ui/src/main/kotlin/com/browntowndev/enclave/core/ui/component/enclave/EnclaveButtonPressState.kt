package com.browntowndev.enclave.core.ui.component.enclave

import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Shared Button Shape Gospel press-morph plumbing (ENC-137, UI_DESIGN_SPEC §8.6):
 * one pressed-state interaction source plus the animated corner and scale both
 * shipped buttons read. The holder carries the live [State] results of
 * `animateDpAsState`/`animateFloatAsState` directly — corner is read via
 * `.value` in composition (subscribing the button scope) and scale inside the
 * `graphicsLayer` lambda, so every animation frame reaches the buttons.
 * Corners/scale come from the active spec's single press-morph value
 * (`EnclaveThemeAccessor.shapes.buttonPressMorph`): Tonal currently rests
 * square (medium corner, pill pending ratification) and presses to 0.96
 * scale with corners unchanged; Neo's [EnclaveButtonPressMorph.noMorph]
 * keeps equal corners and 1.0f scale, so Neo renders pixel-identical.
 *
 * Reduced motion: when the platform animator duration scale is 0
 * (`Settings.Global.ANIMATOR_DURATION_SCALE`, the platform animations-off
 * preference), both animations use `snap()` so press feedback is instant
 * instead of springing; the normal path springs as before.
 */
internal class EnclaveButtonPressState(
    val interactionSource: MutableInteractionSource,
    val corner: State<Dp>,
    val scale: State<Float>,
)

@Composable
internal fun rememberEnclaveButtonPressState(): EnclaveButtonPressState {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val morph = EnclaveThemeAccessor.shapes.buttonPressMorph
    val context = LocalContext.current
    val reducedMotion =
        remember(context) {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }
    val cornerSpec: AnimationSpec<Dp> =
        if (reducedMotion) {
            snap()
        } else {
            spring(stiffness = Spring.StiffnessHigh)
        }
    val scaleSpec: AnimationSpec<Float> =
        if (reducedMotion) {
            snap()
        } else {
            spring(stiffness = Spring.StiffnessHigh)
        }
    val corner =
        animateDpAsState(
            targetValue = if (pressed) morph.pressedCorner else morph.restCorner,
            animationSpec = cornerSpec,
            label = "enclaveButtonCorner",
        )
    val scale =
        animateFloatAsState(
            targetValue = if (pressed) morph.pressScale else 1.0f,
            animationSpec = scaleSpec,
            label = "enclaveButtonPressScale",
        )
    return EnclaveButtonPressState(
        interactionSource = interactionSource,
        corner = corner,
        scale = scale,
    )
}

internal data class EnclaveButtonPressArgs(
    val press: EnclaveButtonPressState,
    val backgroundColor: Color,
    val borderColor: Color,
    val withShadow: Boolean,
    val shadowColor: Color,
    val shadowOffset: Dp,
    val enabled: Boolean,
    val onClick: () -> Unit,
)

/**
 * The one shared button-press modifier chain (ENC-137) used by both shipped
 * buttons, in order: `graphicsLayer` scale (scale [State] read inside the
 * lambda), then [enclaveSurfaceClipClickable] with the animated corner shape
 * (corner [State] read in composition) so ripple and focus indication follow
 * the animated corner instead of the rectangle. The shared chain keeps
 * the clip after the surface (and its hard shadow) and before `clickable`,
 * so the shadow is not clipped while the indication drawn by `clickable` is.
 */
@Composable
internal fun Modifier.enclaveButtonPress(
    enclaveButtonPressArgs: EnclaveButtonPressArgs,
): Modifier {
    return graphicsLayer {
        scaleX = enclaveButtonPressArgs.press.scale.value
        scaleY = enclaveButtonPressArgs.press.scale.value
    }.enclaveSurfaceClipClickable(
        enclaveSurfaceClipClickableArgs = EnclaveSurfaceClipClickableArgs(
            indication = null,
            interactionSource = enclaveButtonPressArgs.press.interactionSource,
            enabled = enclaveButtonPressArgs.enabled,
            onClick = enclaveButtonPressArgs.onClick,
            backgroundColor = enclaveButtonPressArgs.backgroundColor,
            borderColor = enclaveButtonPressArgs.borderColor,
            withShadow = enclaveButtonPressArgs.withShadow,
            shadowColor = enclaveButtonPressArgs.shadowColor,
            shadowOffset = enclaveButtonPressArgs.shadowOffset,
        ),
        shape = RoundedCornerShape(enclaveButtonPressArgs.press.corner.value),
    )
}
