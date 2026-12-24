package com.browntowndev.enclave.feature.settings

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

private const val PREVIEW_EXTRA_MODEL_COUNT = 240
private const val PREVIEW_PRICE_MOD = 15
private const val PREVIEW_PROMPT_STEP = 0.25
private const val PREVIEW_PROMPT_BASE = 0.10
private const val PREVIEW_COMPLETION_STEP = 0.80
private const val PREVIEW_COMPLETION_BASE = 0.40

private val previewExtraLabs =
    listOf(
        "meta-llama",
        "mistralai",
        "deepseek",
        "qwen",
        "cohere",
        "x-ai",
        "perplexity",
        "amazon",
        "microsoft",
        "inflection",
        "ai21",
        "NousResearch",
        "togethercomputer",
        "fireworks-ai",
        "groq-hosted-research",
        "snowflake",
        "databricks",
        "01-ai",
        "bytedance-seed",
        "allenai",
    )

internal val previewEnabledModelRows: List<EnabledModelUi> =
    listOf(
        EnabledModelUi(
            id = "anthropic/claude-sonnet-4.5",
            displayName = "Anthropic: Claude Sonnet 4.5",
            lab = "anthropic",
            priceLabel = "$3.00 in / $15.00 out per 1M tokens",
            contextLabel = "1,000,000 context",
            capabilityLabel = "Vision · Reasoning",
            isEnabled = true,
        ),
        EnabledModelUi(
            id = "openai/gpt-5",
            displayName = "OpenAI: GPT-5",
            lab = "openai",
            priceLabel = "$1.25 in / $10.00 out per 1M tokens",
            contextLabel = "400,000 context",
            capabilityLabel = "Vision · Reasoning",
            isEnabled = true,
        ),
        EnabledModelUi(
            id = "google/gemini-2.5-pro-experimental-long-context",
            displayName = "Google: Gemini 2.5 Pro Experimental Long Context",
            lab = "google",
            priceLabel = "$1.25 in / $10.00 out per 1M tokens",
            contextLabel = "2,000,000 context",
            capabilityLabel = "Vision · Reasoning",
            isEnabled = false,
        ),
        EnabledModelUi(
            id = "nvidia/nemotron-3.5-super-vl:free",
            displayName = "NVIDIA: Nemotron 3.5 Super VL (free)",
            lab = "nvidia",
            priceLabel = "",
            contextLabel = "1,000,000 context",
            capabilityLabel = "Vision · Reasoning",
            isEnabled = false,
        ),
    ) +
        (1..PREVIEW_EXTRA_MODEL_COUNT).map { index ->
            val lab = previewExtraLabs[index % previewExtraLabs.size]
            val prompt =
                String.format(
                    java.util.Locale.US,
                    "%.2f",
                    (index % PREVIEW_PRICE_MOD) * PREVIEW_PROMPT_STEP + PREVIEW_PROMPT_BASE,
                )
            val completion =
                String.format(
                    java.util.Locale.US,
                    "%.2f",
                    (index % PREVIEW_PRICE_MOD) * PREVIEW_COMPLETION_STEP + PREVIEW_COMPLETION_BASE,
                )
            val context = listOf("32,768", "65,536", "128,000", "200,000", "1,000,000")[index % 5]
            EnabledModelUi(
                id = "$lab/foundation-model-v${index % 5 + 1}-$index",
                displayName = "$lab: Foundation Model v${index % 5 + 1}.${index % 9} Instruct",
                lab = lab,
                priceLabel = "$$prompt in / $$completion out per 1M tokens",
                contextLabel = "$context context",
                capabilityLabel = if (index % 3 == 0) "Vision" else "",
                isEnabled = false,
            )
        }

internal val previewEnabledModelsState =
    EnabledModelsUiState(
        tab = ModelConfigurationTabUi.ENABLED_MODELS,
        catalogStatus = EnabledModelsCatalogStatusUi.LOADED,
        builtAtMillis = 1_700_000_000_000L,
        labs = previewEnabledModelRows.map { it.lab }.distinct().sorted(),
        models = previewEnabledModelRows,
        enabledCount = 2,
        totalCount = previewEnabledModelRows.size,
    )

internal val previewEmptySearchState =
    previewEnabledModelsState.copy(
        searchQuery = "nonexistent-model-xyz",
        models = emptyList(),
        enabledCount = 1,
    )

internal val previewProvidersDownModelsState =
    previewEnabledModelsState.copy(
        models =
            previewEnabledModelsState.models.mapIndexed { index, model ->
                if (index == 0) model.copy(allProvidersDown = true) else model
            },
    )

internal val previewPickerModelsState =
    previewEnabledModelsState.copy(selectedLab = "anthropic")

internal val previewAvailableOnlyModelsState =
    previewProvidersDownModelsState.copy(
        availableOnly = true,
        // The mapper hides the providers-down row under available-only.
        models = previewProvidersDownModelsState.models.drop(1),
    )

internal val previewSortNameAscendingState =
    previewEnabledModelsState.copy(
        sort = EnabledModelsSortUi.NAME,
        sortDirection = EnabledModelsSortDirectionUi.ASCENDING,
    )

internal val previewSortNameDescendingState =
    previewEnabledModelsState.copy(
        sort = EnabledModelsSortUi.NAME,
        sortDirection = EnabledModelsSortDirectionUi.DESCENDING,
    )

internal val previewSortPriceDescendingState =
    previewEnabledModelsState.copy(
        sort = EnabledModelsSortUi.PRICE,
        sortDirection = EnabledModelsSortDirectionUi.DESCENDING,
    )

internal val previewSortPriceAscendingState =
    previewEnabledModelsState.copy(
        sort = EnabledModelsSortUi.PRICE,
        sortDirection = EnabledModelsSortDirectionUi.ASCENDING,
    )

internal val previewSortContextAscendingState =
    previewEnabledModelsState.copy(
        sort = EnabledModelsSortUi.CONTEXT,
        sortDirection = EnabledModelsSortDirectionUi.ASCENDING,
    )

internal val previewSortContextDescendingState =
    previewEnabledModelsState.copy(
        sort = EnabledModelsSortUi.CONTEXT,
        sortDirection = EnabledModelsSortDirectionUi.DESCENDING,
    )

internal val previewFailedModelsState =
    EnabledModelsUiState(
        tab = ModelConfigurationTabUi.ENABLED_MODELS,
        catalogStatus = EnabledModelsCatalogStatusUi.FAILED,
    )

internal val previewLoadingModelsState =
    EnabledModelsUiState(
        tab = ModelConfigurationTabUi.ENABLED_MODELS,
        catalogStatus = EnabledModelsCatalogStatusUi.LOADING,
    )

internal val previewSignedOutModelsState =
    EnabledModelsUiState(
        tab = ModelConfigurationTabUi.ENABLED_MODELS,
        catalogStatus = EnabledModelsCatalogStatusUi.SIGNED_OUT,
    )

@Composable
internal fun PreviewEnabledModelsHost(state: EnabledModelsUiState) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EnclaveSectionHeader(text = "Enabled Models")
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            EnabledModelsList(
                state = state,
                onSearchQueryChange = {},
                onLabChange = {},
                onSortSelection = { _, _ -> },
                onToggleEnabledModel = { _, _ -> },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Preview(showBackground = true, name = "Enabled Models - Populated (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Populated (Dark)")
@Composable
private fun PreviewEnabledModelsList() {
    EnclaveTheme { PreviewEnabledModelsHost(previewEnabledModelsState) }
}

@Preview(showBackground = true, name = "Enabled Models - Providers Down (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Providers Down (Dark)")
@Composable
private fun PreviewEnabledModelsProvidersDown() {
    EnclaveTheme { PreviewEnabledModelsHost(previewProvidersDownModelsState) }
}

@Preview(showBackground = true, name = "Enabled Models - Failed (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Failed (Dark)")
@Composable
private fun PreviewEnabledModelsFailed() {
    EnclaveTheme { PreviewEnabledModelsHost(previewFailedModelsState) }
}

@Preview(showBackground = true, name = "Enabled Models - Loading (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Loading (Dark)")
@Composable
private fun PreviewEnabledModelsLoading() {
    EnclaveTheme { PreviewEnabledModelsHost(previewLoadingModelsState) }
}

@Preview(showBackground = true, name = "Enabled Models - Empty Search (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Empty Search (Dark)")
@Composable
private fun PreviewEnabledModelsEmpty() {
    EnclaveTheme { PreviewEnabledModelsHost(previewEmptySearchState) }
}

@Preview(showBackground = true, name = "Enabled Models - Signed Out (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Signed Out (Dark)")
@Composable
private fun PreviewEnabledModelsSignedOut() {
    EnclaveTheme { PreviewEnabledModelsHost(previewSignedOutModelsState) }
}
