package com.browntowndev.enclave.feature.download

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Shared animated pill-clipped linear progress bar for download headers,
 * file rows, extraction progress, and optional pack cards (ENC-856).
 */
@Composable
internal fun DownloadProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    animationLabel: String = "downloadProgress",
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 200, easing = LinearEasing),
        label = animationLabel,
    )
    LinearProgressIndicator(
        progress = { animatedProgress },
        modifier =
            modifier
                .fillMaxWidth()
                .clip(EnclaveThemeAccessor.shapes.pillShape),
        trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
        strokeCap = StrokeCap.Butt,
    )
}
