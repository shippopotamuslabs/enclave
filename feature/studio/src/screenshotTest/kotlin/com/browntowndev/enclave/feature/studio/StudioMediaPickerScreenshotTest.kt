package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.application.usecase.media.MediaPickerModel
import com.browntowndev.enclave.application.usecase.media.MediaPickerModelSource
import com.browntowndev.enclave.application.usecase.media.StudioCapablePresets
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask

/** ENC-1315 goldens: Studio image picker listing Fal models from BYOK and Enclave Cloud. */

private val pickerAssets =
    StudioCapablePresets(localAssets = emptyList(), mediaAssets = emptyList()).toPickerUi(
        listOf(
            MediaPickerModel(
                source = MediaPickerModelSource.BYOK_FAL,
                modelId = "nvidia/cosmos-3-super/text-to-image",
                displayName = "Cosmos 3 Super TTI",
                capability = MediaCapability.IMAGE,
                tasks = setOf(MediaTask.TEXT_TO_IMAGE),
                credentialAlias = "vaulted:fal-cred-1",
                presetAssetIds = listOf(MediaProviderId("cosmos-preset")),
            ),
            MediaPickerModel(
                source = MediaPickerModelSource.BYOK_FAL,
                modelId = "fal-ai/flux/schnell",
                displayName = "Flux Schnell",
                capability = MediaCapability.IMAGE,
                tasks = setOf(MediaTask.TEXT_TO_IMAGE),
                credentialAlias = "vaulted:fal-cred-1",
            ),
            MediaPickerModel(
                source = MediaPickerModelSource.PROVIDED_FAL,
                modelId = "fal-ai/flux/dev",
                displayName = "Flux Dev",
                capability = MediaCapability.IMAGE,
                tasks = setOf(MediaTask.TEXT_TO_IMAGE),
            ),
            MediaPickerModel(
                source = MediaPickerModelSource.PROVIDED_FAL,
                modelId = "ideogram-ai/ideogram-v3",
                displayName = "Ideogram V3",
                capability = MediaCapability.IMAGE,
                tasks = setOf(MediaTask.TEXT_TO_IMAGE),
            ),
        ),
    )

@PreviewTest
@Preview(name = "StudioMediaPicker Tonal Light", showBackground = true)
@Composable
fun StudioMediaPickerTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { MediaPickerSample() }
}

@PreviewTest
@Preview(name = "StudioMediaPicker Tonal Dark", showBackground = true)
@Composable
fun StudioMediaPickerTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { MediaPickerSample() }
}

@Composable
private fun MediaPickerSample() {
    Surface(color = MaterialTheme.colorScheme.surface) {
        ModelPickerPane(
            assets = pickerAssets,
            selectedId = "cosmos-preset",
            modelTypeLabel = "Image",
            callbacks = ModelPickerPaneCallbacks(onStageSelection = {}, onConfirm = {}, onCancel = {}),
            modifier = Modifier.width(360.dp),
        )
    }
}
