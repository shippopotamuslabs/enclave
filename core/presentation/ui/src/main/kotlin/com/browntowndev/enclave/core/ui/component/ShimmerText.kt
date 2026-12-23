package com.browntowndev.enclave.core.ui.component

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun ShimmerText(
    text: String,
    baseColor: Color,
    highlightColor: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (enabled) {
        val shimmerProgress = rememberEnclaveShimmer(label = "shimmer").progressState

        val bandStrength = (1f - highlightColor.alpha).coerceIn(0f, 1f)
        Text(
            text = text,
            style = style.copy(color = baseColor),
            modifier =
                modifier
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithCache {
                        onDrawWithContent {
                            drawContent()
                            val offset = shimmerProgress.value * 1000f
                            val brush =
                                Brush.linearGradient(
                                    colors =
                                        listOf(
                                            Color.Transparent,
                                            Color.Black.copy(alpha = bandStrength),
                                            Color.Transparent,
                                        ),
                                    start = Offset(offset - 200f, 0f),
                                    end = Offset(offset, 0f),
                                )
                            drawRect(brush = brush, blendMode = BlendMode.DstOut)
                        }
                    },
        )
    } else {
        Text(
            text = text,
            style = style.copy(color = baseColor),
            modifier = modifier,
        )
    }
}
