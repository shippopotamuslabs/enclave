package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * ENC-138 glass pair: the app bar chrome over colorful stacked content.
 * Tonal glass (state supplied) vs Tonal solid (no state), plus Neo with a
 * state supplied (glass gate off, bar stays opaque). The JVM screenshot
 * renderer may not execute real blur — goldens show what actually
 * rendered; style values are pinned by unit tests instead.
 */
@PreviewTest
@Preview(name = "AppBarChrome Tonal Glass Light", showBackground = true)
@Composable
fun AppBarChromeTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        AppBarChromeSample(withGlassState = true)
    }
}

@PreviewTest
@Preview(name = "AppBarChrome Tonal Glass Dark", showBackground = true)
@Composable
fun AppBarChromeTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        AppBarChromeSample(withGlassState = true)
    }
}

@PreviewTest
@Preview(name = "AppBarChrome Tonal Solid Light", showBackground = true)
@Composable
fun AppBarChromeTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        AppBarChromeSample(withGlassState = false)
    }
}

@PreviewTest
@Preview(name = "AppBarChrome Tonal Solid Dark", showBackground = true)
@Composable
fun AppBarChromeTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        AppBarChromeSample(withGlassState = false)
    }
}

@PreviewTest
@Preview(name = "AppBarChrome Neo Light", showBackground = true)
@Composable
fun AppBarChromeNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        AppBarChromeSample(withGlassState = true)
    }
}

@PreviewTest
@Preview(name = "AppBarChrome Neo Dark", showBackground = true)
@Composable
fun AppBarChromeNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        AppBarChromeSample(withGlassState = true)
    }
}

@Composable
private fun AppBarChromeSample(withGlassState: Boolean) {
    val hazeState = rememberHazeState()
    Box(modifier = Modifier.width(280.dp).height(180.dp)) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .then(if (withGlassState) Modifier.hazeSource(state = hazeState) else Modifier),
        ) {
            Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFFE5484D)))
            Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF3E63DD)))
            Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF30A46C)))
        }
        EnclaveAppBarChrome(hazeState = if (withGlassState) hazeState else null) {
            Text(
                text = "Glass Bar",
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
