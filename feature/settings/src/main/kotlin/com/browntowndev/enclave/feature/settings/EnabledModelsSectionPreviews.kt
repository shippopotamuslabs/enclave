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
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import java.util.Locale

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

private val previewExtraContexts = listOf(32_768, 65_536, 128_000, 200_000, 1_000_000)

/**
 * One preview row plus the numeric sort keys production carries on its
 * sortable rows (ENC-1075 R2-12), so preview states sort with the same
 * keys and tie behavior instead of copying sort fields onto an
 * unsorted list.
 */
private data class PreviewEnabledModelSource(
    val ui: EnabledModelUi,
    val priceSortKey: Double,
    val contextSortKey: Int,
)

private val previewEnabledModelSources: List<PreviewEnabledModelSource> =
    listOf(
        PreviewEnabledModelSource(
            ui =
                EnabledModelUi(
                    id = "anthropic/claude-sonnet-4.5",
                    displayName = "Anthropic: Claude Sonnet 4.5",
                    lab = "anthropic",
                    priceLabel = "$3.00 in / $15.00 out per 1M tokens",
                    contextLabel = "1,000,000 context",
                    capabilityLabel = "Vision · Reasoning",
                    isEnabled = true,
                ),
            priceSortKey = 3.0 + 15.0,
            contextSortKey = 1_000_000,
        ),
        PreviewEnabledModelSource(
            ui =
                EnabledModelUi(
                    id = "openai/gpt-5",
                    displayName = "OpenAI: GPT-5",
                    lab = "openai",
                    priceLabel = "$1.25 in / $10.00 out per 1M tokens",
                    contextLabel = "400,000 context",
                    capabilityLabel = "Vision · Reasoning",
                    isEnabled = true,
                ),
            priceSortKey = 1.25 + 10.0,
            contextSortKey = 400_000,
        ),
        PreviewEnabledModelSource(
            ui =
                EnabledModelUi(
                    id = "google/gemini-2.5-pro-experimental-long-context",
                    displayName = "Google: Gemini 2.5 Pro Experimental Long Context",
                    lab = "google",
                    priceLabel = "$1.25 in / $10.00 out per 1M tokens",
                    contextLabel = "2,000,000 context",
                    capabilityLabel = "Vision · Reasoning",
                    isEnabled = false,
                ),
            priceSortKey = 1.25 + 10.0,
            contextSortKey = 2_000_000,
        ),
        PreviewEnabledModelSource(
            ui =
                EnabledModelUi(
                    id = "nvidia/nemotron-3.5-super-vl:free",
                    displayName = "NVIDIA: Nemotron 3.5 Super VL (free)",
                    lab = "nvidia",
                    priceLabel = "",
                    contextLabel = "1,000,000 context",
                    capabilityLabel = "Vision · Reasoning",
                    isEnabled = false,
                ),
            priceSortKey = 0.0,
            contextSortKey = 1_000_000,
        ),
    ) +
        (1..PREVIEW_EXTRA_MODEL_COUNT).map { index ->
            val lab = previewExtraLabs[index % previewExtraLabs.size]
            val promptValue = (index % PREVIEW_PRICE_MOD) * PREVIEW_PROMPT_STEP + PREVIEW_PROMPT_BASE
            val completionValue = (index % PREVIEW_PRICE_MOD) * PREVIEW_COMPLETION_STEP + PREVIEW_COMPLETION_BASE
            val prompt = String.format(Locale.US, "%.2f", promptValue)
            val completion = String.format(Locale.US, "%.2f", completionValue)
            val contextValue = previewExtraContexts[index % 5]
            val context = String.format(Locale.US, "%,d", contextValue)
            PreviewEnabledModelSource(
                ui =
                    EnabledModelUi(
                        id = "$lab/foundation-model-v${index % 5 + 1}-$index",
                        displayName = "$lab: Foundation Model v${index % 5 + 1}.${index % 9} Instruct",
                        lab = lab,
                        priceLabel = "$$prompt in / $$completion out per 1M tokens",
                        contextLabel = "$context context",
                        capabilityLabel = if (index % 3 == 0) "Vision" else "",
                        isEnabled = false,
                    ),
                priceSortKey = promptValue + completionValue,
                contextSortKey = contextValue,
            )
        }

internal val previewEnabledModelRows: List<EnabledModelUi> = previewEnabledModelSources.map { it.ui }

/** Preview rows sorted with the exact production comparator helper (ENC-1075 R2-12). */
private fun sortedPreviewModels(option: EnabledModelsSortOptionUi): List<EnabledModelUi> =
    previewEnabledModelSources
        .sortedByEnabledModelsOption(
            option = option,
            displayName = { it.ui.displayName },
            price = { it.priceSortKey },
            context = { it.contextSortKey },
            category = { it.ui.categoryLabel },
        ).map { it.ui }

internal val previewEnabledModelsState =
    EnabledModelsUiState(
        accountPresence = AccountPresenceUi.SIGNED_IN,
        catalogStatus = EnabledModelsCatalogStatusUi.LOADED,
        builtAtMillis = 1_700_000_000_000L,
        labs = previewEnabledModelRows.map { it.lab }.distinct().sorted(),
        selectedLabs = previewEnabledModelRows.map { it.lab }.distinct().toSet(),
        // Section counts stay at their defaults: the screenshot goldens for
        // these previews encode the precomputed-headline fixture exactly.
        cloud =
            EnabledModelsSectionRowsUi(
                models = sortedPreviewModels(EnabledModelsSortOptionUi.NAME_ASCENDING),
            ),
    )

internal val previewEmptySearchState =
    previewEnabledModelsState.copy(
        searchQuery = "nonexistent-model-xyz",
        cloud = previewEnabledModelsState.cloud.copy(models = emptyList()),
    )

internal val previewProvidersDownModelsState =
    previewEnabledModelsState.copy(
        cloud =
            previewEnabledModelsState.cloud.copy(
                models =
                    previewEnabledModelsState.cloud.models.mapIndexed { index, model ->
                        if (index == 0) model.copy(allProvidersDown = true) else model
                    },
            ),
    )

internal val previewPickerModelsState =
    previewEnabledModelsState.copy(selectedLabs = setOf("anthropic", "deepseek", "google"))

internal val previewAvailableOnlyModelsState =
    previewProvidersDownModelsState.copy(
        availableOnly = true,
        // The mapper hides the providers-down row under available-only.
        cloud = previewProvidersDownModelsState.cloud.copy(models = previewProvidersDownModelsState.cloud.models.drop(1)),
    )

internal val previewEnabledOnlyModelsState =
    previewEnabledModelsState.copy(
        enabledOnly = true,
        // The mapper keeps enabled rows only under enabled-only (ENC-1159).
        cloud = previewEnabledModelsState.cloud.copy(models = previewEnabledModelsState.cloud.models.filter { it.isEnabled }),
    )

private fun previewSortState(option: EnabledModelsSortOptionUi): EnabledModelsUiState =
    previewEnabledModelsState.copy(
        sortOption = option,
        cloud = previewEnabledModelsState.cloud.copy(models = sortedPreviewModels(option)),
    )

internal val previewSortNameAscendingState = previewSortState(EnabledModelsSortOptionUi.NAME_ASCENDING)

internal val previewSortNameDescendingState = previewSortState(EnabledModelsSortOptionUi.NAME_DESCENDING)

internal val previewSortPriceDescendingState = previewSortState(EnabledModelsSortOptionUi.PRICE_DESCENDING)

internal val previewSortPriceAscendingState = previewSortState(EnabledModelsSortOptionUi.PRICE_ASCENDING)

internal val previewSortContextAscendingState = previewSortState(EnabledModelsSortOptionUi.CONTEXT_ASCENDING)

internal val previewSortContextDescendingState = previewSortState(EnabledModelsSortOptionUi.CONTEXT_DESCENDING)

internal val previewFailedModelsState =
    EnabledModelsUiState(
        catalogStatus = EnabledModelsCatalogStatusUi.FAILED,
    )

internal val previewLoadingModelsState =
    EnabledModelsUiState(
        catalogStatus = EnabledModelsCatalogStatusUi.LOADING,
    )

internal val previewSignedOutModelsState =
    EnabledModelsUiState(
        catalogStatus = EnabledModelsCatalogStatusUi.SIGNED_OUT,
    )

/**
 * Preview scaffold for the Enabled Models section (ENC-1075 R2-4).
 * [overlay] stages sheet body content over the full page, as the
 * picker and sort hosts do: a live modal sheet records blank in the
 * preview harness.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PreviewEnabledModelsHost(
    state: EnabledModelsUiState,
    overlay: (@Composable () -> Unit)? = null,
) {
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
                modifier = Modifier.weight(1f),
            )
        }
        if (overlay != null) {
            // Sheet chrome mirroring EnclaveStagedSheet / the live
            // EnclaveModalBottomSheet: sheetShape surface, spec drag
            // handle, screen horizontal padding, 24.dp bottom padding.
            val spec = EnclaveThemeAccessor.spec
            EnclaveSurface(
                shape = spec.shapes.sheetShape,
                color = spec.colors.surfaceRaised,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
                            .padding(bottom = 24.dp),
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        BottomSheetDefaults.DragHandle(
                            width = 32.dp,
                            height = 4.dp,
                            shape = spec.shapes.sheetHandleShape,
                            color = spec.colors.textMuted,
                        )
                    }
                    overlay()
                }
            }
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

@Preview(showBackground = true, name = "Enabled Models - Available Only (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Available Only (Dark)")
@Composable
private fun PreviewEnabledModelsAvailableOnly() {
    EnclaveTheme { PreviewEnabledModelsHost(previewAvailableOnlyModelsState) }
}

@Preview(showBackground = true, name = "Enabled Models - Signed Out (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Signed Out (Dark)")
@Composable
private fun PreviewEnabledModelsSignedOut() {
    EnclaveTheme { PreviewEnabledModelsHost(previewSignedOutModelsState) }
}
