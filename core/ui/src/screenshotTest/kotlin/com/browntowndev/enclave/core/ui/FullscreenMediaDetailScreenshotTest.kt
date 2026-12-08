package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.FULLSCREEN_MEDIA_ANIMATE_DISABLED_TOOLTIP
import com.browntowndev.enclave.core.ui.component.FullscreenMediaAction
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionPlacement
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionsOverlay
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionsSheetContent
import com.browntowndev.enclave.core.ui.component.FullscreenMediaDetailScaffold
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Studio Detail chrome goldens (ENC-427): the production
 * [FullscreenMediaDetailScaffold] over colored media bands in both families
 * x Light + Dark, plus the Tonal glass pair (hosted, bar glazed over the
 * bands) and the solid pair (no host, bar in-flow), the staged actions
 * sheet, and the empty state. Robolectric goldens prove tint/translucency,
 * not a real blur of detailed content; the blur itself is exercised on
 * device.
 */

private val detailActions =
    listOf(
        FullscreenMediaAction(
            icon = Icons.Default.Share,
            label = "Share",
            onClick = {},
            placement = FullscreenMediaActionPlacement.PrimaryBar,
        ),
        FullscreenMediaAction(
            icon = Icons.Default.Download,
            label = "Save",
            onClick = {},
            placement = FullscreenMediaActionPlacement.PrimaryBar,
        ),
        FullscreenMediaAction(
            icon = Icons.Default.Edit,
            label = "Edit",
            onClick = {},
        ),
        FullscreenMediaAction(
            icon = Icons.Default.Movie,
            label = "Animate",
            onClick = {},
            enabled = false,
            disabledTooltip = FULLSCREEN_MEDIA_ANIMATE_DISABLED_TOOLTIP,
        ),
        FullscreenMediaAction(
            icon = Icons.Default.Delete,
            label = "Delete",
            onClick = {},
            isDestructive = true,
        ),
    )

@Composable
private fun DetailMediaBands() {
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFFE5484D)),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF3E63DD)),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF30A46C)),
        )
    }
}

@Composable
private fun DetailScene(useHost: Boolean) {
    val scene: @Composable () -> Unit = {
        FullscreenMediaDetailScaffold(onClose = {}, hasContent = true) {
            Box(modifier = Modifier.fillMaxSize()) {
                DetailMediaBands()
                FullscreenMediaActionsOverlay(
                    prompt = "Cinematic mountain lake at sunrise",
                    actions = detailActions,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
    if (useHost) {
        EnclaveGlassHost(content = scene)
    } else {
        scene()
    }
}

@Composable
private fun EmptyScene() {
    FullscreenMediaDetailScaffold(onClose = {}, hasContent = false) { }
}

@Composable
private fun SheetScene() {
    EnclaveStagedSheet {
        FullscreenMediaActionsSheetContent(
            actions =
                detailActions.filter {
                    it.placement == FullscreenMediaActionPlacement.SheetOnly
                },
            onDismiss = {},
            onAction = {},
        )
    }
}

@PreviewTest
@Preview(name = "StudioDetail Tonal Light", showBackground = true)
@Composable
fun StudioDetailTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DetailScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "StudioDetail Tonal Dark", showBackground = true)
@Composable
fun StudioDetailTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DetailScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "StudioDetail Tonal Glass Light", showBackground = true)
@Composable
fun StudioDetailTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DetailScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "StudioDetail Tonal Glass Dark", showBackground = true)
@Composable
fun StudioDetailTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DetailScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "StudioDetail Neo Light", showBackground = true)
@Composable
fun StudioDetailNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DetailScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "StudioDetail Neo Dark", showBackground = true)
@Composable
fun StudioDetailNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DetailScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "StudioDetailEmpty Tonal Light", showBackground = true)
@Composable
fun StudioDetailEmptyTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EmptyScene()
    }
}

@PreviewTest
@Preview(name = "StudioDetailEmpty Tonal Dark", showBackground = true)
@Composable
fun StudioDetailEmptyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EmptyScene()
    }
}

@PreviewTest
@Preview(name = "StudioDetailEmpty Neo Light", showBackground = true)
@Composable
fun StudioDetailEmptyNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EmptyScene()
    }
}

@PreviewTest
@Preview(name = "StudioDetailEmpty Neo Dark", showBackground = true)
@Composable
fun StudioDetailEmptyNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EmptyScene()
    }
}

@PreviewTest
@Preview(name = "StudioDetailSheet Tonal Light", showBackground = true)
@Composable
fun StudioDetailSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SheetScene()
    }
}

@PreviewTest
@Preview(name = "StudioDetailSheet Tonal Dark", showBackground = true)
@Composable
fun StudioDetailSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SheetScene()
    }
}

@PreviewTest
@Preview(name = "StudioDetailSheet Neo Light", showBackground = true)
@Composable
fun StudioDetailSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SheetScene()
    }
}

@PreviewTest
@Preview(name = "StudioDetailSheet Neo Dark", showBackground = true)
@Composable
fun StudioDetailSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SheetScene()
    }
}
