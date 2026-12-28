package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBottomBarChrome
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import dev.chrisbanes.haze.hazeSource

/**
 * ENC-1167 bottom chrome pair: the shared bottom bar over colorful stacked
 * content, mirroring the EnclaveAppBarChrome goldens. Tonal glass (state
 * supplied) vs Tonal solid (no state). The JVM screenshot renderer may not
 * execute real blur — goldens show what actually rendered; style values are
 * pinned by unit tests instead.
 */
@PreviewTest
@Preview(name = "BottomBarChrome Tonal Glass Light", showBackground = true)
@Composable
fun BottomBarChromeTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false) {
        BottomBarChromeScene(useHost = true, barTextColor = MaterialTheme.colorScheme.onSurface)
    }
}

@PreviewTest
@Preview(name = "BottomBarChrome Tonal Glass Dark", showBackground = true)
@Composable
fun BottomBarChromeTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        BottomBarChromeScene(useHost = true, barTextColor = MaterialTheme.colorScheme.onSurface)
    }
}

@PreviewTest
@Preview(name = "BottomBarChrome Tonal Solid Light", showBackground = true)
@Composable
fun BottomBarChromeTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false) {
        BottomBarChromeScene(useHost = false, barTextColor = MaterialTheme.colorScheme.onSurface)
    }
}

@PreviewTest
@Preview(name = "BottomBarChrome Tonal Solid Dark", showBackground = true)
@Composable
fun BottomBarChromeTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        BottomBarChromeScene(useHost = false, barTextColor = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun BottomBarChromeScene(useHost: Boolean, barTextColor: Color) {
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.width(280.dp).height(180.dp)) {
            if (useHost) {
                val hazeState = rememberGlassHazeState()
                GlassBarBands(
                    modifier = if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier,
                )
            } else {
                GlassBarBands()
            }
            Column(modifier = Modifier.fillMaxSize()) {
                Spacer(modifier = Modifier.weight(1f))
                EnclaveBottomBarChrome {
                    Text(
                        text = "Glass Bottom Bar",
                        color = barTextColor,
                    )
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
