package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.EnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import java.util.Locale

/** Lab prefix of an OpenRouter model id (`vendor/model`); blank ids map to empty. */
internal fun labForModelId(modelId: String): String = modelId.substringBefore('/').trim()

internal fun formatPriceLabel(
    promptUsdPerMillion: Double,
    completionUsdPerMillion: Double,
): String {
    if (promptUsdPerMillion <= 0 && completionUsdPerMillion <= 0) return ""
    val prompt = String.format(Locale.US, "%.2f", promptUsdPerMillion)
    val completion = String.format(Locale.US, "%.2f", completionUsdPerMillion)
    return "$$prompt in / $$completion out per 1M tokens"
}

internal fun formatContextLabel(contextLength: Int): String {
    if (contextLength <= 0) return ""
    val grouped = String.format(Locale.US, "%,d", contextLength)
    return "$grouped context"
}

/**
 * Sorted slot display labels for one model (ENC-644): the single formatter
 * behind both the row's assigned-slot line and the toggle blocked message,
 * so both surfaces list slots in the same order.
 */
internal fun sortedAssignedSlotLabels(slots: Collection<ModelType>): List<String> =
    slots.map { it.displayLabel }.sorted()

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
 * back to the roster default-enabled set (`defaultEnabledIds`), a seeded
 * store is authoritative even when empty.
 * Search matches name, id, and lab. Lab values come from the model id prefix.
 */
internal fun buildEnabledModelsUiState(
    enabledState: EnabledModelsState,
    transient: EnabledModelsTransientState,
    defaultModels: List<DefaultModelAssignment>,
    catalog: List<ProvidedRosterModel>,
    defaultEnabledIds: Set<String> = emptySet(),
): EnabledModelsUiState {
    // Unseeded stores fall back to the roster default-enabled set;
    // seeded stores (user toggles) stay authoritative (ENC-1042).
    val effectiveIds = enabledState.effectiveEnabledIds(defaultEnabledIds)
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
                        isEnabled = model.modelId in effectiveIds,
                        assignedSlotLabels =
                            sortedAssignedSlotLabels(
                                EnabledModelsPolicy.activeProvidedSlotsForModel(
                                    modelId = model.modelId,
                                    assignments = defaultModels,
                                ),
                            ),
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
