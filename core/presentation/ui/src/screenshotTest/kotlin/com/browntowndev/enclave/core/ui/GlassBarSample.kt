package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBottomBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import dev.chrisbanes.haze.hazeSource

/**
 * Shared colored-bands sample for the glass screenshot tests (ENC-421 Chomp
 * F5): a 280.dp x 180.dp box of three 64.dp bands. [modifier] applies to the
 * bands column, so a caller can register it as a haze source where the
 * golden needs one.
 */
@Composable
internal fun GlassBarBands(modifier: Modifier = Modifier) {
    Box(modifier = Modifier.width(280.dp).height(180.dp)) {
        Column(modifier = modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFFE5484D)))
            Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF3E63DD)))
            Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF30A46C)))
        }
    }
}

/**
 * Single scene shared by the glass screenshot tests (ENC-421 Chomp F5
 * round 2): the colored bands with `EnclaveAppBarChrome` over them in a
 * 280.dp x 180.dp box. [useScaffold] selects the `EnclaveTabScaffold`
 * overlay-top-bar composition (GlassHost test) over the bands-as-source
 * composition with the bar overlaid in the same box (AppBarChrome test).
 * [useHost] wraps the scene in `EnclaveGlassHost`; [barTextColor] keeps each
 * test's own text-color source. [bottomBar] swaps the top chrome for
 * `EnclaveBottomBarChrome` pinned at the foot of the box, sharing the same
 * host/haze wiring (`useScaffold` applies only to the top chrome).
 */
@Composable
internal fun GlassBarScene(
    useHost: Boolean,
    useScaffold: Boolean,
    barTextColor: Color,
    bottomBar: Boolean = false,
) {
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.width(280.dp).height(180.dp)) {
            if (useScaffold) {
                EnclaveTabScaffold(
                    topBar = {
                        EnclaveAppBarChrome {
                            Text(
                                text = "Glass Bar",
                                color = barTextColor,
                            )
                        }
                    },
                    overlayTopBar = true,
                    horizontalPadding = 0.dp,
                ) { _ ->
                    GlassBarBands()
                }
            } else {
                if (useHost) {
                    val hazeState = rememberGlassHazeState()
                    GlassBarBands(
                        modifier = if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier,
                    )
                } else {
                    GlassBarBands()
                }
                if (bottomBar) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Spacer(modifier = Modifier.weight(1f))
                        EnclaveBottomBarChrome {
                            Text(
                                text = "Glass Bottom Bar",
                                color = barTextColor,
                            )
                        }
                    }
                } else {
                    EnclaveAppBarChrome {
                        Text(
                            text = "Glass Bar",
                            color = barTextColor,
                        )
                    }
                }
            }
        }
    }
    if (useHost) {
        EnclaveGlassHost(content = content)
    } else {
        content()
    }
}
