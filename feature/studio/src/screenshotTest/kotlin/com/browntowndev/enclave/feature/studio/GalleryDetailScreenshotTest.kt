package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveFullscreenActionsSheetScene
import com.browntowndev.enclave.core.ui.testing.EnclaveFullscreenDetailScene
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.config.MediaCapability

/**
 * Gallery Detail chrome goldens (ENC-429): the production fullscreen
 * detail scaffold the gallery route shares with Studio
 * Detail (ENC-427), staged with the production galleryDetailActions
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

@PreviewTest
@Preview(name = "GalleryDetail Tonal Light", showBackground = true)
@Composable
fun GalleryDetailTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveFullscreenDetailScene(prompt = galleryDetailSampleAsset.prompt, actions = galleryDetailSampleActions, useHost = false)
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Tonal Dark", showBackground = true)
@Composable
fun GalleryDetailTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveFullscreenDetailScene(prompt = galleryDetailSampleAsset.prompt, actions = galleryDetailSampleActions, useHost = false)
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Tonal Glass Light", showBackground = true)
@Composable
fun GalleryDetailTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveFullscreenDetailScene(prompt = galleryDetailSampleAsset.prompt, actions = galleryDetailSampleActions, useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Tonal Glass Dark", showBackground = true)
@Composable
fun GalleryDetailTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveFullscreenDetailScene(prompt = galleryDetailSampleAsset.prompt, actions = galleryDetailSampleActions, useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Neo Light", showBackground = true)
@Composable
fun GalleryDetailNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveFullscreenDetailScene(prompt = galleryDetailSampleAsset.prompt, actions = galleryDetailSampleActions, useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryDetail Neo Dark", showBackground = true)
@Composable
fun GalleryDetailNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveFullscreenDetailScene(prompt = galleryDetailSampleAsset.prompt, actions = galleryDetailSampleActions, useHost = true)
    }
}

@PreviewTest
@Preview(name = "GalleryDetailSheet Tonal Light", showBackground = true)
@Composable
fun GalleryDetailSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveFullscreenActionsSheetScene(actions = galleryDetailSampleActions)
    }
}

@PreviewTest
@Preview(name = "GalleryDetailSheet Tonal Dark", showBackground = true)
@Composable
fun GalleryDetailSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveFullscreenActionsSheetScene(actions = galleryDetailSampleActions)
    }
}

@PreviewTest
@Preview(name = "GalleryDetailSheet Neo Light", showBackground = true)
@Composable
fun GalleryDetailSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveFullscreenActionsSheetScene(actions = galleryDetailSampleActions)
    }
}

@PreviewTest
@Preview(name = "GalleryDetailSheet Neo Dark", showBackground = true)
@Composable
fun GalleryDetailSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveFullscreenActionsSheetScene(actions = galleryDetailSampleActions)
    }
}
