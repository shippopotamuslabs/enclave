package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * Circular progress indicator on the Material 3 [CircularProgressIndicator]
 * primitive (ENC-1070): the former custom arc renderer is deleted.
 * [strokeCap] stays [StrokeCap.Butt] so the arc ends match the shipped
 * rendering (M3's default is rounded caps), and the visible ring track
 * keeps the caller's [trackColor] instead of M3's trackless indeterminate
 * default. The default 32.dp layout size is preserved: a caller-provided
 * size in [modifier] still wins, exactly as the former
 * `modifier.size(32.dp)` chain resolved.
 *
 * Pass [progress] for a determinate indicator (0f–1f); omit it for
 * indeterminate. Determinate progress reads stay deferred in the caller
 * lambda, as before. The primitive adds progress semantics the former
 * renderer lacked (determinate range info; indeterminate state).
 */
@Composable
fun EnclaveCircularProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.outlineVariant,
    strokeWidth: Dp = 3.dp,
    progress: (() -> Float)? = null,
) {
    val sizedModifier = modifier.size(32.dp)
    if (progress == null) {
        CircularProgressIndicator(
            modifier = sizedModifier,
            color = color,
            strokeWidth = strokeWidth,
            trackColor = trackColor,
            strokeCap = StrokeCap.Butt,
            gapSize = 0.dp,
        )
    } else {
        CircularProgressIndicator(
            progress = progress,
            modifier = sizedModifier,
            color = color,
            strokeWidth = strokeWidth,
            trackColor = trackColor,
            strokeCap = StrokeCap.Butt,
            gapSize = 0.dp,
        )
    }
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
