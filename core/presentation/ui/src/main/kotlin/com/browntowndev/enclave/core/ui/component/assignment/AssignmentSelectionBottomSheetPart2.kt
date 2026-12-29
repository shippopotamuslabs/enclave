package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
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
internal fun AssignmentSelectionFooterRow(
    selection: AssignmentSelection?,
    onDismiss: () -> Unit,
    onSelect: (AssignmentSelection) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EnclaveSecondaryButton(
            text = "Cancel",
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
        )
        EnclavePrimaryButton(
            text = "Confirm",
            onClick = { selection?.let(onSelect) },
            enabled = selection != null,
            modifier = Modifier.weight(1f),
        )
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

@Preview(showBackground = true, name = "Assignment Selection Content")
@Composable
private fun PreviewAssignmentSelectionContent() {
    EnclaveTheme {
        AssignmentSelectionContent(
            modifier = Modifier.padding(bottom = 32.dp),
            slotLabel = "Main",
            localAssets = emptyList(),
            apiAssets = emptyList(),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Preview(showBackground = true, name = "Assignment Selection Provided (Light)")
@Preview(
    showBackground = true,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
    name = "Assignment Selection Provided (Dark)",
)
@Composable
private fun PreviewAssignmentSelectionProvided() {
    EnclaveTheme {
        AssignmentSelectionContent(
            modifier = Modifier.padding(bottom = 32.dp),
            slotLabel = "Main",
            localAssets = emptyList(),
            apiAssets = emptyList(),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            providedAssets =
                listOf(
                    ProvidedModelAssetUi(
                        modelId = "openai/gpt-5",
                        displayName = "OpenAI: GPT-5",
                        isMultimodal = true,
                    ),
                    ProvidedModelAssetUi(
                        modelId = "deepseek/deepseek-chat-v3.1",
                        displayName = "DeepSeek: DeepSeek V3.1",
                    ),
                    ProvidedModelAssetUi(
                        modelId = "meta-llama/llama-3.3-70b-instruct",
                        displayName = "Meta Llama: Llama 3.3 70B Instruct",
                        isMultimodal = true,
                        contextLength = 131072,
                        promptUsdPerMillion = 0.59,
                        completionUsdPerMillion = 0.79,
                        supportsReasoning = true,
                        allProvidersDown = true,
                    ),
                ),
            selectedProvidedModelId = "openai/gpt-5",
            onDismiss = {},
            onSelect = {},
        )
    }
}
