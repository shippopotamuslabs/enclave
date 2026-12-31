package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

internal fun androidx.compose.foundation.lazy.LazyListScope.assignmentProvidedItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
    showBadges: Boolean,
) {
    item(key = "provided_partner_infrastructure_note", contentType = "assignment_provided_note") {
        Text(
            text = "Runs on partner infrastructure via OpenRouter",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    items(
        items = lists.providedAssets,
        key = { "provided_${it.modelId}" },
        contentType = { "assignment_provided_asset" },
    ) { asset ->
        val showChips = showBadges
        val footerDetail = if (showChips) asset.pickerFooterDetail() else null
        EnclaveChevronCard(
            title = asset.displayName,
            subtitle = asset.modelId,
            footer =
                if (footerDetail != null) {
                    "Enclave Cloud • $footerDetail"
                } else {
                    "Enclave Cloud"
                },
            isMultimodal = asset.isMultimodal,
            badges = if (showChips) asset.providedPickerBadges() else emptyList(),
            showProvidersDownChip = asset.allProvidersDown,
            showDataCollectionChip = asset.requiresDataCollection,
            isSelected = (selection as? AssignmentSelection.Provided)?.modelId == asset.modelId,
            onClick = { onSelectionChange(AssignmentSelection.Provided(asset.modelId)) },
        )
    }
}

// ENC-1311: preset-bearing provider tabs list providers, not assets. A
// provider row advertises its preset count and opens the preset list on
// tap; selection happens on a preset row there. One tap target, one
// behavior, mirroring the Local/BYOK rows above.
internal fun androidx.compose.foundation.lazy.LazyListScope.assignmentTtsItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onOpenTtsConfig: (ApiProviderUi, List<TtsProviderAssetUi>) -> Unit,
) {
    val selectedId = (selection as? AssignmentSelection.Tts)?.id
    items(
        items = lists.ttsAssets.groupBy { it.provider }.entries.toList(),
        key = { "tts_provider_${it.key.name}" },
        contentType = { "assignment_tts_provider" },
    ) { (provider, assets) ->
        EnclaveChevronCard(
            title = provider.displayName,
            subtitle = assets.map { it.displayName }.distinct().joinToString(" • "),
            footer = "${assets.size} Preset(s) available",
            isSelected = selectedId != null && assets.any { it.id == selectedId },
            onClick = { onOpenTtsConfig(provider, assets) },
        )
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.assignmentLiveVoiceItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onOpenLiveVoiceConfig: (ApiProviderUi, List<LiveVoiceProviderAssetUi>) -> Unit,
) {
    val selectedId = (selection as? AssignmentSelection.LiveVoice)?.id
    items(
        items = lists.liveVoiceAssets.groupBy { it.provider }.entries.toList(),
        key = { "live_voice_provider_${it.key.name}" },
        contentType = { "assignment_live_voice_provider" },
    ) { (provider, assets) ->
        EnclaveChevronCard(
            title = provider.displayName,
            subtitle = assets.map { it.displayName }.distinct().joinToString(" • "),
            footer = "${assets.size} Preset(s) available",
            isSelected = selectedId != null && assets.any { it.id == selectedId },
            onClick = { onOpenLiveVoiceConfig(provider, assets) },
        )
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.assignmentMediaItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onOpenMediaConfig: (ApiProviderUi, List<MediaProviderAssetUi>) -> Unit,
) {
    val selectedId = (selection as? AssignmentSelection.Media)?.id
    items(
        items = lists.mediaAssets.groupBy { it.provider }.entries.toList(),
        key = { "media_provider_${it.key.name}" },
        contentType = { "assignment_media_provider" },
    ) { (provider, assets) ->
        EnclaveChevronCard(
            title = provider.displayName,
            subtitle = assets.map { it.displayName }.distinct().joinToString(" • "),
            footer = "${assets.size} Preset(s) available",
            isSelected = selectedId != null && assets.any { it.id == selectedId },
            onClick = { onOpenMediaConfig(provider, assets) },
        )
    }
}
