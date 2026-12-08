package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionPlacement
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionsOverlay
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionsSheetContent
import com.browntowndev.enclave.core.ui.component.FullscreenMediaDetailScaffold
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.config.MediaCapability

/**
 * Gallery Detail chrome goldens (ENC-429): the production
 * [FullscreenMediaDetailScaffold] the gallery route shares with Studio
 * Detail (ENC-427), staged with the production [galleryDetailActions]
 * list — including the album-context Move and Delete actions — over
 * colored media bands in both families x Light + Dark, plus the Tonal
 * glass pair (hosted, bar glazed over the bands) and the solid pair (no
 * host, bar in-flow). The actions-sheet scene stages the sheet-only
 * gallery actions through the shared sheet harness (a live modal sheet
 * records blank in the preview harness; ENC-444 precedent). Robolectric
 * goldens prove tint/translucency, not a real blur of detailed content;
 * the blur itself is exercised on device.
 */

private val galleryDetailSampleAsset =
    StudioMediaUi(
        id = "asset-1",
        localUri = "file:///preview.png",
        prompt = "Cinematic mountain lake at sunrise",
        mediaType = MediaCapability.IMAGE,
        createdAt = 1L,
    )

private val galleryDetailSampleActions =
    galleryDetailActions(
        asset = galleryDetailSampleAsset,
        hasImageToVideoModel = false,
        onEdit = {},
        onAnimate = {},
        onQuickAnimate = {},
        onSave = {},
        onShare = {},
        onMove = {},
        onDelete = {},
    )

@Composable
private fun GalleryDetailMediaBands() {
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
private fun GalleryDetailScene(useHost: Boolean) {
    val scene: @Composable () -> Unit = {
        FullscreenMediaDetailScaffold(onClose = {}, hasContent = true) {
            Box(modifier = Modifier.fillMaxSize()) {
                GalleryDetailMediaBands()
                FullscreenMediaActionsOverlay(
                    prompt = galleryDetailSampleAsset.prompt,
                    actions = galleryDetailSampleActions,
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
private fun GalleryDetailSheetScene() {
    EnclaveStagedSheet {
        FullscreenMediaActionsSheetContent(
            actions =
                galleryDetailSampleActions.filter {
                    it.placement == FullscreenMediaActionPlacement.SheetOnly
                },
            onDismiss = {},
            onAction = {},
        )
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Tonal Light", showBackground = true)
@Composable
fun GalleryDetailTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        GalleryDetailScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Tonal Dark", showBackground = true)
@Composable
fun GalleryDetailTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GalleryDetailScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Tonal Glass Light", showBackground = true)
@Composable
fun GalleryDetailTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        GalleryDetailScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Tonal Glass Dark", showBackground = true)
@Composable
fun GalleryDetailTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GalleryDetailScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Neo Light", showBackground = true)
@Composable
fun GalleryDetailNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GalleryDetailScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Neo Dark", showBackground = true)
@Composable
fun GalleryDetailNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GalleryDetailScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryDetailSheet Tonal Light", showBackground = true)
@Composable
fun GalleryDetailSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        GalleryDetailSheetScene()
    }
}

@PreviewTest
@Preview(name = "GalleryDetailSheet Tonal Dark", showBackground = true)
@Composable
fun GalleryDetailSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GalleryDetailSheetScene()
    }
}

@PreviewTest
@Preview(name = "GalleryDetailSheet Neo Light", showBackground = true)
@Composable
fun GalleryDetailSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GalleryDetailSheetScene()
    }
}

@PreviewTest
@Preview(name = "GalleryDetailSheet Neo Dark", showBackground = true)
@Composable
fun GalleryDetailSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GalleryDetailSheetScene()
    }
}
