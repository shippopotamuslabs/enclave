package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi

@Preview(name = "Image detail", showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun StudioDetailImagePreview() {
    DetailContent(
        detailContentArgs = DetailContentArgs(
            assets = listOf(previewAsset()),
            initialIndex = 0,
            videoGenerationState = VideoGenerationState.Idle,
            hasImageToVideoModel = true,
            onEdit = {},
            onAnimate = { _, _, _ -> },
            onSave = {},
            onShare = {},
            onDelete = {},
        ),
    )
}

@Preview(name = "Loading animation", showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun StudioDetailLoadingPreview() {
    DetailContent(
        detailContentArgs = DetailContentArgs(
            assets = listOf(previewAsset()),
            initialIndex = 0,
            videoGenerationState = VideoGenerationState.Loading("asset-1"),
            hasImageToVideoModel = true,
            onEdit = {},
            onAnimate = { _, _, _ -> },
            onSave = {},
            onShare = {},
            onDelete = {},
        ),
    )
}

@Preview(name = "Generated video", showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun StudioDetailVideoPreview() {
    DetailContent(
        detailContentArgs = DetailContentArgs(
            assets = listOf(previewAsset()),
            initialIndex = 0,
            videoGenerationState = VideoGenerationState.Success("asset-1", "file:///preview.mp4"),
            hasImageToVideoModel = true,
            onEdit = {},
            onAnimate = { _, _, _ -> },
            onSave = {},
            onShare = {},
            onDelete = {},
        ),
    )
}

private fun previewAsset(): StudioMediaUi =
    StudioMediaUi(
        id = "asset-1",
        localUri = "file:///preview.png",
        prompt = "Cinematic mountain lake at sunrise",
        mediaType = AlbumMediaTypeUi.IMAGE,
        createdAt = 1L,
    )
