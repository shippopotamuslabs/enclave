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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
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
import com.browntowndev.enclave.domain.model.config.EnabledModelsState

internal const val ENABLED_MODELS_PARTNER_LINE = "Runs on partner infrastructure via OpenRouter"

private val sortChipLabels =
    listOf(
        EnabledModelsSortUi.NAME to "Name",
        EnabledModelsSortUi.PRICE to "Price",
        EnabledModelsSortUi.CONTEXT to "Context",
    )

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun EnabledModelsList(
    state: EnabledModelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onLabChange: (String?) -> Unit,
    onSortChange: (EnabledModelsSortUi) -> Unit,
    onToggleEnabledModel: (String, Boolean) -> Unit,
    onToggleByokModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onToggleLocalModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        enabledModelsHeaderItems(
            state = state,
            onSearchQueryChange = onSearchQueryChange,
            onLabChange = onLabChange,
            onSortChange = onSortChange,
        )
        if (state.models.isEmpty() && state.byokModels.isEmpty() && state.localModels.isEmpty()) {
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
        enabledModelsSubsectionItems(
            models = state.byokModels,
            totalCount = state.byokTotalCount,
            headerKey = "enabled-byok-header",
            keyPrefix = "byok-",
            header = {
                EnabledModelsSubsectionHeader(
                    text = "OpenRouter BYOK",
                    enabledCount = state.byokEnabledCount,
                    totalCount = state.byokTotalCount,
                )
            },
            onToggle = onToggleByokModelEnabled,
        )
        enabledModelsSubsectionItems(
            models = state.localModels,
            totalCount = state.localTotalCount,
            headerKey = "enabled-local-header",
            keyPrefix = "local-",
            header = {
                EnabledModelsSubsectionHeader(
                    text = "Local",
                    enabledCount = state.localEnabledCount,
                    totalCount = state.localTotalCount,
                )
            },
            onToggle = onToggleLocalModelEnabled,
        )
    }
}

// ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: a holder would scatter the subsection identity, counts, header, and toggle callback callers must unpack.
@Suppress("LongParameterList")
private fun LazyListScope.enabledModelsSubsectionItems(
    models: List<EnabledModelUi>,
    totalCount: Int,
    headerKey: String,
    keyPrefix: String,
    header: @Composable () -> Unit,
    onToggle: (String, Boolean) -> Unit,
) {
    // Render the header whenever the unfiltered catalog is non-empty,
    // even when search filters every row out.
    if (totalCount == 0) return
    item(key = headerKey) {
        header()
    }
    items(items = models, key = { model -> "$keyPrefix${model.id}" }) { model ->
        EnabledModelRow(
            model = model,
            onCheckedChange = { enabled -> onToggle(model.id, enabled) },
        )
    }
}

@Composable
private fun EnabledModelsSubsectionHeader(
    text: String,
    enabledCount: Int,
    totalCount: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
        EnclaveSectionHeader(text = text)
        Text(
            text = "$enabledCount of $totalCount models enabled",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

private fun LazyListScope.enabledModelsHeaderItems(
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

private fun LazyListScope.enabledModelsCountItem(state: EnabledModelsUiState) {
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
                ).padding(horizontal = ShippopotamusSpacing.s16, vertical = ShippopotamusSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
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

private val previewEnabledModelsState =
    buildEnabledModelsUiState(
        enabledState =
            EnabledModelsState(
                enabledModelIds = setOf("anthropic/claude-sonnet-4.5", "openai/gpt-5"),
                isSeeded = true,
            ),
        transient = EnabledModelsTransientState(tab = ModelConfigurationTabUi.ENABLED_MODELS),
        defaultModels = emptyList(),
        catalog =
            listOf(
                com.browntowndev.enclave.domain.model.config.ProvidedRosterModel(
                    modelId = "anthropic/claude-sonnet-4.5",
                    displayName = "Anthropic: Claude Sonnet 4.5",
                    isMultimodal = true,
                    contextLength = 0,
                    promptUsdPerMillion = 0.0,
                    completionUsdPerMillion = 0.0,
                    supportsReasoning = false,
                ),
                com.browntowndev.enclave.domain.model.config.ProvidedRosterModel(
                    modelId = "openai/gpt-5",
                    displayName = "OpenAI: GPT-5",
                    isMultimodal = true,
                    contextLength = 0,
                    promptUsdPerMillion = 0.0,
                    completionUsdPerMillion = 0.0,
                    supportsReasoning = false,
                ),
            ),
        defaultEnabledIds = setOf("anthropic/claude-sonnet-4.5", "openai/gpt-5"),
    )

@Preview(showBackground = true, name = "Enabled Models Section")
@Composable
private fun PreviewEnabledModelsList() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            EnclaveSectionHeader(text = "Enabled Models")
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            EnabledModelsList(
                state = previewEnabledModelsState,
                onSearchQueryChange = {},
                onLabChange = {},
                onSortChange = {},
                onToggleEnabledModel = { _, _ -> },
                modifier = Modifier.height(420.dp),
            )
        }
    }
}
