package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.application.usecase.media.MediaPickerModel
import com.browntowndev.enclave.application.usecase.media.MediaPickerModelSource
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionTab
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/** ENC-1315 goldens: Image Generation role sheet listing enabled Fal models from BYOK and Enclave Cloud. */

private val currentPreset =
    MediaProviderAsset(
        id = MediaProviderId("current-preset"),
        displayName = "Cosmos 3 Super TTI",
        provider = ApiProvider.FAL,
        capability = MediaCapability.IMAGE,
        modelName = "nvidia/cosmos-3-super/text-to-image",
        credentialAlias = "vaulted:fal-cred-1",
        tasks = setOf(MediaTask.TEXT_TO_IMAGE),
    )

private val pickerModels =
    listOf(
        MediaPickerModel(
            source = MediaPickerModelSource.BYOK_FAL,
            modelId = "nvidia/cosmos-3-super/text-to-image",
            displayName = "Cosmos 3 Super TTI",
            capability = MediaCapability.IMAGE,
            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
            credentialAlias = "vaulted:fal-cred-1",
            presetAssetIds = listOf(currentPreset.id),
            isCurrentAssignment = true,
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
    )

@PreviewTest
@Preview(name = "MediaRolePicker Tonal Light", showBackground = true)
@Composable
fun MediaRolePickerTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { MediaRolePickerSample() }
}

@PreviewTest
@Preview(name = "MediaRolePicker Tonal Dark", showBackground = true)
@Composable
fun MediaRolePickerTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { MediaRolePickerSample() }
}

@Composable
private fun MediaRolePickerSample() {
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = "Image Generation",
            localAssets = emptyList(),
            apiAssets = emptyList(),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = pickerModels.toMediaPickerAssets(listOf(currentPreset)),
            initialTab = AssignmentSelectionTab.Media,
            initialSelection = AssignmentSelection.Media(currentPreset.id.value),
            onDismiss = {},
            onSelect = {},
        )
    }
}
