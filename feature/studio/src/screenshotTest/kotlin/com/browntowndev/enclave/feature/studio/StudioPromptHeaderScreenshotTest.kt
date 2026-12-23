package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import com.browntowndev.enclave.feature.studio.components.PromptHeaderDivider
import dev.chrisbanes.haze.hazeSource

/**
 * Goldens for the migrated prompt header divider (ENC-420):
 * header background colors, typography, screen padding accessor, and the
 * flush-top shape composed from spec extraSmallCorner (exercised via the
 * omitTopBorder branch). The 40.dp action size has no spec role.
 * The TonalGlass pair hosts the divider over haze-source bands because
 * ENC-420 touches this glazed surface's tokens.
 */
@PreviewTest
@Preview(name = "StudioPromptHeader Tonal Light", showBackground = true)
@Composable
fun StudioPromptHeaderTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        StudioPromptHeaderSample()
    }
}

@PreviewTest
@Preview(name = "StudioPromptHeader Tonal Dark", showBackground = true)
@Composable
fun StudioPromptHeaderTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        StudioPromptHeaderSample()
    }
}

@PreviewTest
@Preview(name = "StudioPromptHeader Tonal Glass Light", showBackground = true)
@Composable
fun StudioPromptHeaderTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false) {
        StudioPromptHeaderGlassSample()
    }
}

@PreviewTest
@Preview(name = "StudioPromptHeader Tonal Glass Dark", showBackground = true)
@Composable
fun StudioPromptHeaderTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        StudioPromptHeaderGlassSample()
    }
}

@Composable
private fun StudioPromptHeaderSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        PromptHeaderDivider(
            prompt = "A wide shot of a lighthouse at dawn, cinematic light",
            isExpanded = false,
            onExpandedChange = {},
            omitTopBorder = true,
        )
    }
}

@Composable
private fun StudioPromptHeaderGlassSample() {
    EnclaveGlassHost {
        Box(modifier = Modifier.width(360.dp).height(340.dp)) {
            val hazeState = rememberGlassHazeState()
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .then(if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier),
            ) {
                Box(Modifier.fillMaxWidth().height(110.dp).background(Color(0xFFE5484D)))
                Box(Modifier.fillMaxWidth().height(110.dp).background(Color(0xFF3E63DD)))
                Box(Modifier.fillMaxWidth().height(120.dp).background(Color(0xFF30A46C)))
            }
            Box(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                PromptHeaderDivider(
                    prompt = "A wide shot of a lighthouse at dawn, cinematic light",
                    isExpanded = false,
                    onExpandedChange = {},
                    omitTopBorder = true,
                )
            }
        }
    }
}
