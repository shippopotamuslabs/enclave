package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * Neo-brutalist circular progress indicator. Uses flat [StrokeCap.Butt] ends and a
 * visible ring track keyed to the neo border colour instead of M3's rounded, trackless default.
 *
 * Pass [progress] for a determinate indicator (0f–1f); omit it for indeterminate.
 */
@Composable
fun EnclaveCircularProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.outlineVariant,
    strokeWidth: Dp = 3.dp,
    progress: (() -> Float)? = null,
) {
    if (progress == null) {
        EnclaveIndeterminateSpinner(modifier = modifier, color = color, trackColor = trackColor, strokeWidth = strokeWidth)
    } else {
        EnclaveDeterminateSpinner(
            modifier = modifier,
            color = color,
            trackColor = trackColor,
            strokeWidth = strokeWidth,
            progress = progress,
        )
    }
}

@Composable
private fun EnclaveIndeterminateSpinner(
    modifier: Modifier,
    color: Color,
    trackColor: Color,
    strokeWidth: Dp,
) {
    val transition = rememberInfiniteTransition(label = "neo_spinner")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 800, easing = LinearEasing),
            ),
        label = "rotation",
    )
    EnclaveSpinnerCanvas(
        modifier = modifier,
        color = color,
        trackColor = trackColor,
        strokeWidth = strokeWidth,
        foregroundStartAngle = { rotation - 90f },
        foregroundSweepAngle = { 270f },
    )
}

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
private fun EnclaveSpinnerCanvas(
    modifier: Modifier,
    color: Color,
    trackColor: Color,
    strokeWidth: Dp,
    foregroundStartAngle: () -> Float,
    foregroundSweepAngle: () -> Float,
) {
    Canvas(modifier = modifier.size(32.dp)) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        val arcTopLeft = Offset(inset, inset)
        val arcSize = Size(size.width - strokePx, size.height - strokePx)
        val style = Stroke(width = strokePx, cap = StrokeCap.Butt)
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = style,
        )
        drawArc(
            color = color,
            startAngle = foregroundStartAngle(),
            sweepAngle = foregroundSweepAngle(),
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = style,
        )
    }
}

@Composable
private fun EnclaveDeterminateSpinner(
    modifier: Modifier,
    color: Color,
    trackColor: Color,
    strokeWidth: Dp,
    progress: () -> Float,
) {
    EnclaveSpinnerCanvas(
        modifier = modifier,
        color = color,
        trackColor = trackColor,
        strokeWidth = strokeWidth,
        foregroundStartAngle = { -90f },
        foregroundSweepAngle = { progress() * 360f },
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF18181B)
@Composable
private fun EnclaveCircularProgressIndicatorPreview() {
    EnclaveTheme {
        EnclaveCircularProgressIndicator()
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF18181B)
@Composable
private fun EnclaveCircularProgressIndicatorDeterminatePreview() {
    EnclaveTheme {
        EnclaveCircularProgressIndicator(progress = { 0.6f })
    }
}
