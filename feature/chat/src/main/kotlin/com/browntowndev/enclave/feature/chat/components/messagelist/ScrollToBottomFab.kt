package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Neo-brutalist scroll-to-bottom control that fades in when the user has scrolled
 * above the bottom, and triggers a smooth scroll to the last item when tapped.
 *
 * The fade runs on an [Animatable] whose value is read only inside the
 * `graphicsLayer` lambda, and the node stays composed while [visible] or
 * while a fade-out is still running: [composed] flips back to false once,
 * when the fade-out completes. Reading the animated alpha in Composition to
 * gate visibility would recompose this FAB on every frame of the 300 ms
 * fade (ENC-1106).
 *
 * Interaction is gated on the plain [visible] boolean rather than the
 * animated alpha: while a fade-out runs the node is still composed for the
 * visual fade, but it is disabled and hidden from accessibility semantics,
 * since alpha alone does not affect hit testing or focus (ENC-1106).
 */
@Composable
internal fun ScrollToBottomFab(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val alpha = remember { Animatable(initialValue = if (visible) 1f else 0f) }
    var composed by remember { mutableStateOf(value = visible) }

    LaunchedEffect(visible) {
        if (visible) {
            composed = true
            alpha.animateTo(targetValue = 1f, animationSpec = tween(durationMillis = 300))
        } else {
            alpha.animateTo(targetValue = 0f, animationSpec = tween(durationMillis = 300))
            composed = false
        }
    }

    if (composed) {
        EnclaveIconButton(
            onClick = onClick,
            icon = Icons.Default.KeyboardArrowDown,
            contentDescription = "Scroll to bottom",
            modifier =
                modifier
                    .then(
                        if (visible) {
                            Modifier
                        } else {
                            Modifier.semantics(mergeDescendants = true) { hideFromAccessibility() }
                        },
                    ).graphicsLayer { this.alpha = alpha.value },
            enabled = visible,
            // Documented container exception (ENC-976): this button floats
            // over scrolling content instead of sitting on a bar, so it keeps
            // its surface container and shadow; the icon tint stays the
            // canonical whitish onSurface default.
            backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
            withShadow = true,
        )
    }
}
