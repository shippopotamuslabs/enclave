package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard

// ENC-1311: preset lists for the preset-bearing provider tabs, mirroring
// the Local/BYOK config lists below.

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

@Composable
internal fun AssignmentLocalConfigList(
    asset: LocalModelAssetUi,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
    showCapabilityChips: Boolean = false,
) {
    LazyColumn(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(asset.configurations, key = { it.id }, contentType = { "assignment_local_config" }) { config ->
            ConfigSelectionCard(
                label = config.displayName,
                subtitle =
                    if (showCapabilityChips) {
                        config.localConfigPickerBadges().joinToString(" • ").takeIf { it.isNotBlank() }
                    } else {
                        null
                    },
                isSelected = (selection as? AssignmentSelection.Local)?.id == config.id,
                onClick = { onSelectionChange(AssignmentSelection.Local(config.id)) },
            )
        }
    }
}

@Composable
internal fun AssignmentApiConfigList(
    asset: ApiModelAssetUi,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
    showCapabilityChips: Boolean = false,
) {
    LazyColumn(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(asset.configurations, key = { it.id }, contentType = { "assignment_api_config" }) { config ->
            val badgeText =
                if (showCapabilityChips) {
                    config.apiConfigPickerBadges().joinToString(" • ")
                } else {
                    ""
                }
            val subtitleParts =
                listOfNotNull(
                    config.modelId.takeIf { it.isNotBlank() },
                    badgeText.takeIf { it.isNotBlank() },
                )
            ConfigSelectionCard(
                label = config.displayName,
                subtitle = subtitleParts.joinToString(" • ").takeIf { it.isNotBlank() },
                isSelected = (selection as? AssignmentSelection.Api)?.id == config.id,
                onClick = { onSelectionChange(AssignmentSelection.Api(config.id)) },
            )
        }
    }
}

@Composable
internal fun ConfigSelectionCard(
    label: String,
    subtitle: String? = null,
    isSelected: Boolean = false,
    onClick: () -> Unit,
) {
    EnclaveSelectionCard(
        title = label,
        subtitle = subtitle,
        isSelected = isSelected,
        onClick = onClick,
    )
}
