package com.browntowndev.enclave.core.ui.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import kotlin.math.hypot

/**
 * A stateless modifier that applies a shimmering effect to a composable's background.
 * Optimized to avoid object allocations in the draw loop by using [drawWithCache]
 * and animating via canvas translation instead of shader recreation.
 *
 * The gradient repeats every diagonal period so [progressState] 0f and 1f look identical
 * (no visible jump on [androidx.compose.animation.core.RepeatMode.Restart]).
 *
 * @param progressState An animated 0f..1f value representing the shimmer progress.
 * @param baseColor The base color of the skeleton item.
 * @param highlightColor The color of the shimmering sweep.
 */
fun Modifier.shimmerEffect(
    progressState: State<Float>,
    baseColor: Color,
    highlightColor: Color,
): Modifier =
    this.drawWithCache {
        val width = size.width
        val height = size.height
        val period = hypot(width.toDouble(), height.toDouble()).toFloat().coerceAtLeast(1f)
        val unitX = width / period
        val unitY = height / period

        // Diagonal cross-shimmer: two base→highlight→base bands over 2× period.
        val brush =
            Brush.linearGradient(
                colorStops =
                    arrayOf(
                        0.0f to baseColor,
                        0.25f to highlightColor,
                        0.5f to baseColor,
                        0.75f to highlightColor,
                        1.0f to baseColor,
                    ),
                start = Offset.Zero,
                end = Offset(width * 2f, height * 2f),
            )

        onDrawBehind {
            val progress = progressState.value.coerceIn(0f, 1f)
            val shift = progress * period

            withTransform({
                translate(left = -shift * unitX, top = -shift * unitY)
            }) {
                drawRect(
                    brush = brush,
                    topLeft = Offset(shift * unitX, shift * unitY),
                    size = size,
                )
            }
        }
    }

/**
 * One running shimmer animation plus the colors it sweeps between
 * (ENC-793). Call sites obtain an instance from [rememberEnclaveShimmer]
 * and pass it to [EnclaveSkeletonBox] or [shimmerEffect] instead of each
 * hand-rolling the same `rememberInfiniteTransition` setup.
 */
class EnclaveShimmer(
    val progressState: State<Float>,
    val baseColor: Color,
    val highlightColor: Color,
) {
    companion object {
        /**
         * An [EnclaveShimmer] frozen at a fixed [progressState], for
         * previews and screenshot samples that need a deterministic frame.
         * Colors default to the canonical [rememberEnclaveShimmer]
         * defaults so samples cannot drift from production rendering.
         */
        @Composable
        fun fixed(
            progressState: State<Float>,
            baseColor: Color = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.05f),
            highlightColor: Color = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.15f),
        ): EnclaveShimmer =
            EnclaveShimmer(
                progressState = progressState,
                baseColor = baseColor,
                highlightColor = highlightColor,
            )
    }
}

/**
 * Applies [shimmer]'s animated sweep to this composable's background.
 * This is the public entry point for non-Box shimmer sites; the
 * three-argument overload below stays for the shared implementation.
 */
fun Modifier.shimmerEffect(shimmer: EnclaveShimmer): Modifier =
    shimmerEffect(
        progressState = shimmer.progressState,
        baseColor = shimmer.baseColor,
        highlightColor = shimmer.highlightColor,
    )

/**
 * Remembers the canonical Enclave shimmer: a 0f..1f progress animated over
 * [durationMillis] with a linear easing, restarting each cycle. The default
 * colors are the values the migrated call sites shared
 * (`textPrimary` at 0.05 / 0.15 alpha); sites that shipped different
 * colors or durations pass them explicitly so rendering is unchanged.
 */
@Composable
fun rememberEnclaveShimmer(
    baseColor: Color = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.05f),
    highlightColor: Color = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.15f),
    durationMillis: Int = 1500,
    label: String = "enclave_shimmer",
): EnclaveShimmer {
    val infiniteTransition = rememberInfiniteTransition(label = label)
    val progressState =
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = durationMillis, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "${label}_progress",
        )
    return EnclaveShimmer(
        progressState = progressState,
        baseColor = baseColor,
        highlightColor = highlightColor,
    )
}

/**
 * A skeleton placeholder box: [modifier] is clipped to [shape] and filled
 * with [shimmer]'s animated sweep. Replaces the repeated
 * `Box(Modifier.clip(shape).shimmerEffect(...))` shape at skeleton sites.
 */
@Composable
fun EnclaveSkeletonBox(
    shimmer: EnclaveShimmer,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    content: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        modifier =
            modifier
                .clip(shape)
                .shimmerEffect(shimmer),
        content = content,
    )
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSkeletonBoxTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveSkeletonBox(shimmer = rememberEnclaveShimmer())
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSkeletonBoxTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveSkeletonBox(shimmer = rememberEnclaveShimmer())
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSkeletonBoxNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveSkeletonBox(shimmer = rememberEnclaveShimmer())
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSkeletonBoxNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveSkeletonBox(shimmer = rememberEnclaveShimmer())
    }
}
