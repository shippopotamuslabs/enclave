package com.browntowndev.enclave.core.ui.testing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import dev.chrisbanes.haze.hazeSource

private val EnclaveGlassBandColors =
    listOf(
        Color(0xFFE5484D),
        Color(0xFF3E63DD),
        Color(0xFF30A46C),
    )

/**
 * Shared colored-bands glass scene for screenshot tests (ENC-425): a
 * [width] x [height] box of colored bands (one per entry in [bandHeights])
 * registered as the haze source when [useHost] is set, with
 * [overlayContent] laid out over them in a full-size column. When
 * [useHost] is set the whole scene is wrapped in `EnclaveGlassHost`;
 * otherwise it renders unhosted (solid-bar pair). Callers keep only their
 * per-feature preview wrappers and pass their production top bar (or
 * other chrome) as [overlayContent], so band colors, heights, and host
 * wiring live in this one harness instead of drifting across copies.
 */
@Composable
fun EnclaveGlassBandsScene(
    width: Dp,
    height: Dp,
    bandHeights: List<Dp>,
    useHost: Boolean,
    overlayContent: @Composable ColumnScope.() -> Unit,
) {
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.width(width).height(height)) {
            val hazeState = if (useHost) rememberGlassHazeState() else null
            Column(
                modifier =
                    Modifier.then(if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier)
                        .fillMaxSize(),
            ) {
                bandHeights.forEachIndexed { index, bandHeight ->
                    Box(Modifier.fillMaxWidth().height(bandHeight).background(EnclaveGlassBandColors[index]))
                }
            }
            Column(modifier = Modifier.fillMaxSize()) {
                overlayContent()
            }
        }
    }
    if (useHost) {
        EnclaveGlassHost(content = content)
    } else {
        content()
    }
}
