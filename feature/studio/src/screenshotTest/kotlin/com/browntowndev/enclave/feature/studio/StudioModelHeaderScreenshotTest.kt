package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.studio.components.StudioOptionsSheetContent

/** ENC-1316 goldens: Studio Settings model header on each tab — named model plus picker chevron. */
@PreviewTest
@Preview(name = "StudioModelHeader Image Tonal Light", showBackground = true)
@Composable
fun StudioModelHeaderImageTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { StudioModelHeaderSample(StudioMediaTypeUi.IMAGE) }
}

@PreviewTest
@Preview(name = "StudioModelHeader Image Tonal Dark", showBackground = true)
@Composable
fun StudioModelHeaderImageTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { StudioModelHeaderSample(StudioMediaTypeUi.IMAGE) }
}

@PreviewTest
@Preview(name = "StudioModelHeader Video Tonal Light", showBackground = true)
@Composable
fun StudioModelHeaderVideoTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { StudioModelHeaderSample(StudioMediaTypeUi.VIDEO) }
}

@PreviewTest
@Preview(name = "StudioModelHeader Video Tonal Dark", showBackground = true)
@Composable
fun StudioModelHeaderVideoTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { StudioModelHeaderSample(StudioMediaTypeUi.VIDEO) }
}

@PreviewTest
@Preview(name = "StudioModelHeader Music Tonal Light", showBackground = true)
@Composable
fun StudioModelHeaderMusicTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { StudioModelHeaderSample(StudioMediaTypeUi.MUSIC) }
}

@PreviewTest
@Preview(name = "StudioModelHeader Music Tonal Dark", showBackground = true)
@Composable
fun StudioModelHeaderMusicTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { StudioModelHeaderSample(StudioMediaTypeUi.MUSIC) }
}

@Composable
private fun StudioModelHeaderSample(mediaType: StudioMediaTypeUi) {
    val (modelName, typeLabel) =
        when (mediaType) {
            StudioMediaTypeUi.IMAGE -> "Juggernaut XL (NPU)" to "Image Generation"
            StudioMediaTypeUi.VIDEO -> "Grok Imagine TTV" to "Video Generation"
            StudioMediaTypeUi.MUSIC -> "Lyria Music" to "Music Generation"
        }
    Surface(color = MaterialTheme.colorScheme.surface) {
        StudioOptionsSheetContent(
            state =
                StudioUiState(
                    mediaType = mediaType,
                    settings =
                        when (mediaType) {
                            StudioMediaTypeUi.IMAGE -> StudioImageSettingsUi()
                            StudioMediaTypeUi.VIDEO -> StudioVideoSettingsUi()
                            StudioMediaTypeUi.MUSIC -> StudioMusicSettingsUi()
                        },
                    activeModelDisplayName = modelName,
                    hasModelPicker = true,
                    resolvedModelTypeLabel = typeLabel,
                ),
            onDismiss = {},
            onUpdateSettings = {},
            onContinualModeChange = {},
            onMediaTypeChange = {},
            onTemplateSelected = {},
            onOpenModelPicker = {},
            onStageModelSelection = {},
            onConfirmModelSelection = {},
            onCancelModelPicker = {},
            modifier = Modifier.width(360.dp),
        )
    }
}
