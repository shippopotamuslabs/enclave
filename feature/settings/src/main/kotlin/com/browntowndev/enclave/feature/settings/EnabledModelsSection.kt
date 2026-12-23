package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal const val ENABLED_MODELS_PARTNER_LINE = "Runs on partner infrastructure via OpenRouter"

private val sortChipLabels =
    listOf(
        EnabledModelsSortUi.NAME to "Name",
        EnabledModelsSortUi.PRICE to "Price",
        EnabledModelsSortUi.CONTEXT to "Context",
    )

// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun EnabledModelsList(
    state: EnabledModelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onLabChange: (String?) -> Unit,
    onSortChange: (EnabledModelsSortUi) -> Unit,
    onToggleEnabledModel: (String, Boolean) -> Unit,
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(top = topPadding, bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        enabledModelsHeaderItems(
            state = state,
            onSearchQueryChange = onSearchQueryChange,
            onLabChange = onLabChange,
            onSortChange = onSortChange,
        )
        if (state.models.isEmpty()) {
            item(key = "enabled-models-empty") {
                Text(
                    text = "No models match your search.",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        } else {
            items(items = state.models, key = { model -> model.id }) { model ->
                EnabledModelRow(
                    model = model,
                    onCheckedChange = { enabled -> onToggleEnabledModel(model.id, enabled) },
                )
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.enabledModelsHeaderItems(
    state: EnabledModelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onLabChange: (String?) -> Unit,
    onSortChange: (EnabledModelsSortUi) -> Unit,
) {
    item(key = "enabled-models-search") {
        EnclaveSearchField(
            value = state.searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = "Search models",
        )
    }
    item(key = "enabled-models-partner-line") {
        Text(
            text = ENABLED_MODELS_PARTNER_LINE,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
    if (state.labs.isNotEmpty()) {
        item(key = "enabled-models-labs") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8)) {
                item(key = "lab-all") {
                    EnclaveFilterChip(
                        label = "All labs",
                        selected = state.selectedLab == null,
                        onClick = { onLabChange(null) },
                    )
                }
                items(items = state.labs, key = { lab -> "lab-$lab" }) { lab ->
                    EnclaveFilterChip(
                        label = lab,
                        selected = state.selectedLab == lab,
                        onClick = { onLabChange(lab) },
                    )
                }
            }
        }
    }
    item(key = "enabled-models-sorts") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8)) {
            items(items = sortChipLabels, key = { (sort, _) -> "sort-$sort" }) { (sort, label) ->
                EnclaveFilterChip(
                    label = label,
                    selected = state.sort == sort,
                    onClick = { onSortChange(sort) },
                )
            }
        }
    }
    enabledModelsCountItem(state = state)
}

private fun androidx.compose.foundation.lazy.LazyListScope.enabledModelsCountItem(state: EnabledModelsUiState) {
    item(key = "enabled-models-count") {
        Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
            Text(
                text = "${state.enabledCount} of ${state.totalCount} models enabled",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            state.blockedMessage?.let { message ->
                Text(
                    text = message,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
    }
}

@Composable
private fun EnabledModelRow(
    model: EnabledModelUi,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
            Text(
                text = model.displayName,
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            val detailLines =
                listOfNotNull(
                    model.lab.takeIf { it.isNotEmpty() },
                    model.priceLabel.takeIf { it.isNotEmpty() },
                    model.contextLabel.takeIf { it.isNotEmpty() },
                    model.capabilityLabel.takeIf { it.isNotEmpty() },
                    model.assignedSlotLabels.takeIf { it.isNotEmpty() }?.let { slots ->
                        "Assigned to ${slots.joinToString()}"
                    },
                )
            detailLines.forEach { line ->
                Text(
                    text = line,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
        EnclaveSwitch(
            checked = model.isEnabled,
            onCheckedChange = onCheckedChange,
        )
    }
}

private val previewEnabledModels =
    listOf(
        EnabledModelUi(
            id = "anthropic/claude-sonnet-4.5",
            displayName = "Anthropic: Claude Sonnet 4.5",
            lab = "anthropic",
            priceLabel = formatPriceLabel(3.0, 15.0),
            contextLabel = formatContextLabel(1_000_000),
            capabilityLabel = capabilityLabelFor(isMultimodal = true, supportsReasoning = true),
            isEnabled = true,
        ),
        EnabledModelUi(
            id = "deepseek/deepseek-chat-v3.1",
            displayName = "DeepSeek: DeepSeek V3.1",
            lab = "deepseek",
            priceLabel = formatPriceLabel(0.25, 0.95),
            contextLabel = formatContextLabel(163_840),
            capabilityLabel = capabilityLabelFor(isMultimodal = false, supportsReasoning = true),
            isEnabled = false,
        ),
        EnabledModelUi(
            id = "google/gemini-3-flash-preview",
            displayName = "Google: Gemini 3 Flash Preview",
            lab = "google",
            priceLabel = formatPriceLabel(0.50, 3.0),
            contextLabel = formatContextLabel(1_048_576),
            capabilityLabel = capabilityLabelFor(isMultimodal = true, supportsReasoning = true),
            isEnabled = false,
        ),
        EnabledModelUi(
            id = "google/gemini-3.1-pro-preview",
            displayName = "Google: Gemini 3.1 Pro Preview",
            lab = "google",
            priceLabel = formatPriceLabel(2.0, 12.0),
            contextLabel = formatContextLabel(1_048_576),
            capabilityLabel = capabilityLabelFor(isMultimodal = true, supportsReasoning = true),
            isEnabled = false,
        ),
        EnabledModelUi(
            id = "openai/gpt-5",
            displayName = "OpenAI: GPT-5",
            lab = "openai",
            priceLabel = formatPriceLabel(1.25, 10.0),
            contextLabel = formatContextLabel(400_000),
            capabilityLabel = capabilityLabelFor(isMultimodal = true, supportsReasoning = true),
            isEnabled = true,
        ),
        EnabledModelUi(
            id = "x-ai/grok-4.20",
            displayName = "SpaceXSI: Grok 4.20",
            lab = "x-ai",
            priceLabel = formatPriceLabel(1.25, 2.50),
            contextLabel = formatContextLabel(2_000_000),
            capabilityLabel = capabilityLabelFor(isMultimodal = true, supportsReasoning = true),
            isEnabled = false,
        ),
    )

@Preview(showBackground = true, name = "Enabled Models Section")
@Composable
private fun PreviewEnabledModelsList() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            EnclaveSectionHeader(text = "Enabled Models")
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            EnabledModelsList(
                state =
                    EnabledModelsUiState(
                        tab = ModelConfigurationTabUi.ENABLED_MODELS,
                        labs = listOf("anthropic", "deepseek", "google", "openai", "x-ai"),
                        models = previewEnabledModels,
                        enabledCount = 2,
                        totalCount = 6,
                    ),
                onSearchQueryChange = {},
                onLabChange = {},
                onSortChange = {},
                onToggleEnabledModel = { _, _ -> },
                topPadding = 0.dp,
                modifier = Modifier.height(420.dp),
            )
        }
    }
}
