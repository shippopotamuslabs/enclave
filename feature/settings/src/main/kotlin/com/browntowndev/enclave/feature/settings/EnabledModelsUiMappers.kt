package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.EnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogModel
import com.browntowndev.enclave.domain.model.config.ProvidedModelCatalog
import java.util.Locale

/** Lab prefix of an OpenRouter model id (`vendor/model`); blank ids map to empty. */
internal fun labForModelId(modelId: String): String = modelId.substringBefore('/').trim()

internal fun formatPriceLabel(
    promptUsdPerMillion: Double,
    completionUsdPerMillion: Double,
): String {
    val prompt = String.format(Locale.US, "%.2f", promptUsdPerMillion)
    val completion = String.format(Locale.US, "%.2f", completionUsdPerMillion)
    return "$$prompt in / $$completion out per 1M tokens"
}

internal fun formatContextLabel(contextLength: Int): String {
    if (contextLength <= 0) return ""
    val grouped = String.format(Locale.US, "%,d", contextLength)
    return "$grouped context"
}

internal fun capabilityLabelFor(
    isMultimodal: Boolean,
    supportsReasoning: Boolean,
): String =
    listOfNotNull(
        "Vision".takeIf { isMultimodal },
        "Reasoning".takeIf { supportsReasoning },
    ).joinToString(" · ")

/**
 * Builds the Enabled Models section state from the catalog, the persisted
 * allowlist, and the transient search/filter/sort state (ENC-644).
 *
 * The allowlist follows [EnabledModelsState] rules: an unseeded store falls
 * back to the full catalog, a seeded store is authoritative even when empty.
 * Search matches name, id, and lab. Lab values come from the model id prefix.
 */
internal fun buildEnabledModelsUiState(
    enabledState: EnabledModelsState,
    transient: EnabledModelsTransientState,
    defaultModels: List<DefaultModelAssignment>,
    catalog: List<ProvidedCatalogModel> = ProvidedModelCatalog.models,
): EnabledModelsUiState {
    val catalogIds = catalog.map { it.modelId }.toSet()
    val effectiveIds = enabledState.effectiveEnabledIds(catalogIds)
    val rows =
        catalog.map { model ->
            SortableEnabledModelRow(
                ui =
                    EnabledModelUi(
                        id = model.modelId,
                        displayName = model.displayName,
                        lab = labForModelId(model.modelId),
                        priceLabel = formatPriceLabel(model.promptUsdPerMillion, model.completionUsdPerMillion),
                        contextLabel = formatContextLabel(model.contextLength),
                        capabilityLabel = capabilityLabelFor(model.isMultimodal, model.supportsReasoning),
                        isMultimodal = model.isMultimodal,
                        supportsReasoning = model.supportsReasoning,
                        isEnabled = model.modelId in effectiveIds,
                        assignedSlotLabels =
                            EnabledModelsPolicy
                                .activeProvidedSlotsForModel(modelId = model.modelId, assignments = defaultModels)
                                .map { it.displayLabel }
                                .sorted(),
                    ),
                priceSortKey = model.promptUsdPerMillion + model.completionUsdPerMillion,
                contextSortKey = model.contextLength,
            )
        }
    val query = transient.searchQuery.trim().lowercase(Locale.US)
    val filtered =
        rows.filter { row ->
            (transient.selectedLab == null || row.ui.lab == transient.selectedLab) &&
                (
                    query.isEmpty() ||
                        row.ui.displayName.lowercase(Locale.US).contains(query) ||
                        row.ui.id.lowercase(Locale.US).contains(query) ||
                        row.ui.lab.lowercase(Locale.US).contains(query)
                )
        }
    val sorted =
        when (transient.sort) {
            EnabledModelsSortUi.NAME -> filtered.sortedBy { it.ui.displayName.lowercase(Locale.US) }
            EnabledModelsSortUi.PRICE -> filtered.sortedBy { it.priceSortKey }
            EnabledModelsSortUi.CONTEXT -> filtered.sortedByDescending { it.contextSortKey }
        }
    return EnabledModelsUiState(
        tab = transient.tab,
        searchQuery = transient.searchQuery,
        selectedLab = transient.selectedLab,
        labs = rows.map { it.ui.lab }.distinct().sorted(),
        sort = transient.sort,
        models = sorted.map { it.ui },
        enabledCount = rows.count { it.ui.isEnabled },
        totalCount = rows.size,
        blockedMessage = transient.blockedMessage,
    )
}

private data class SortableEnabledModelRow(
    val ui: EnabledModelUi,
    val priceSortKey: Double,
    val contextSortKey: Int,
)
