package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

// ENC-1311: preset lists for the preset-bearing provider tabs, mirroring
// the Local/BYOK config lists in AssignmentSelectionBottomSheetPart2.

@Composable
internal fun AssignmentConfigListContent(
    state: AssignmentSelectionView,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
    showCapabilityChips: Boolean,
) {
    when (state) {
        is AssignmentSelectionView.LocalConfigList ->
            AssignmentLocalConfigList(
                asset = state.asset,
                selection = selection,
                onSelectionChange = onSelectionChange,
                showCapabilityChips = showCapabilityChips,
            )
        is AssignmentSelectionView.ApiConfigList ->
            AssignmentApiConfigList(
                asset = state.asset,
                selection = selection,
                onSelectionChange = onSelectionChange,
                showCapabilityChips = showCapabilityChips,
            )
        is AssignmentSelectionView.TtsConfigList ->
            AssignmentTtsConfigList(
                assets = state.assets,
                selection = selection,
                onSelectionChange = onSelectionChange,
            )
        is AssignmentSelectionView.LiveVoiceConfigList ->
            AssignmentLiveVoiceConfigList(
                assets = state.assets,
                selection = selection,
                onSelectionChange = onSelectionChange,
            )
        is AssignmentSelectionView.MediaConfigList ->
            AssignmentMediaConfigList(
                assets = state.assets,
                selection = selection,
                onSelectionChange = onSelectionChange,
            )
        is AssignmentSelectionView.AssetList -> Unit
    }
}

@Composable
internal fun AssignmentTtsConfigList(
    assets: List<TtsProviderAssetUi>,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
) {
    LazyColumn(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(assets, key = { it.id }, contentType = { "assignment_tts_config" }) { asset ->
            ConfigSelectionCard(
                label = asset.displayName,
                subtitle =
                    if (asset.voiceName.isBlank()) {
                        asset.provider.displayName
                    } else {
                        "${asset.provider.displayName} • ${asset.voiceName}"
                    },
                isSelected = (selection as? AssignmentSelection.Tts)?.id == asset.id,
                onClick = { onSelectionChange(AssignmentSelection.Tts(asset.id)) },
            )
        }
    }
}

@Composable
internal fun AssignmentLiveVoiceConfigList(
    assets: List<LiveVoiceProviderAssetUi>,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
) {
    LazyColumn(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(assets, key = { it.id }, contentType = { "assignment_live_voice_config" }) { asset ->
            ConfigSelectionCard(
                label = asset.displayName,
                subtitle =
                    if (asset.voiceName.isBlank()) {
                        asset.provider.displayName
                    } else {
                        "${asset.provider.displayName} • ${asset.voiceName}"
                    },
                isSelected = (selection as? AssignmentSelection.LiveVoice)?.id == asset.id,
                onClick = { onSelectionChange(AssignmentSelection.LiveVoice(asset.id)) },
            )
        }
    }
}

@Composable
internal fun AssignmentMediaConfigList(
    assets: List<MediaProviderAssetUi>,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
) {
    LazyColumn(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(assets, key = { it.id }, contentType = { "assignment_media_config" }) { asset ->
            ConfigSelectionCard(
                label = asset.displayName,
                subtitle = "${asset.provider.displayName} • ${asset.modelName}",
                isSelected = (selection as? AssignmentSelection.Media)?.id == asset.id,
                onClick = { onSelectionChange(AssignmentSelection.Media(asset.id)) },
            )
        }
    }
}

/** Sheet-action failure shown inside the sheet (ENC-1311). */
@Composable
internal fun AssignmentSelectionErrorMessage(errorMessage: String?) {
    errorMessage?.let { message ->
        Text(
            text = message,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.error,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp),
        )
    }
}
