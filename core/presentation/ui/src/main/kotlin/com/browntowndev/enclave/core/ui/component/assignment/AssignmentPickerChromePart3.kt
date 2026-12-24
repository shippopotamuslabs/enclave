package com.browntowndev.enclave.core.ui.component.assignment

private fun parsePrice(raw: String): Double? = raw.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }

private fun parseContext(raw: String): Int? = raw.trim().toIntOrNull()?.takeIf { it > 0 }

private fun ApiModelAssetUi.minPromptPrice(): Double? =
    configurations.mapNotNull { parsePrice(it.promptPriceUsdPerMillion) }.minOrNull()

private fun ApiModelAssetUi.maxContext(): Int? =
    configurations.mapNotNull { parseContext(it.contextWindow) }.maxOrNull()

private fun LocalModelAssetUi.maxContext(): Int? =
    configurations.mapNotNull { parseContext(it.contextWindow) }.maxOrNull()

/**
 * Sorts Provided rows (ENC-639 item 7). Price ascending and context descending;
 * unknown (zero) values sort last so missing data degrades to a stable name order.
 */
internal fun List<ProvidedModelAssetUi>.sortedProvidedForPicker(sort: AssignmentPickerSort): List<ProvidedModelAssetUi> =
    when (sort) {
        AssignmentPickerSort.Name -> sortedBy { it.displayName.lowercase() }
        AssignmentPickerSort.Price ->
            sortedWith(
                compareBy<ProvidedModelAssetUi> { it.promptUsdPerMillion <= 0.0 }
                    .thenBy { it.promptUsdPerMillion }
                    .thenBy { it.displayName.lowercase() },
            )
        AssignmentPickerSort.Context ->
            sortedWith(
                compareByDescending<ProvidedModelAssetUi> { it.contextLength }
                    .thenBy { it.displayName.lowercase() },
            )
    }

/**
 * Sorts BYOK assets (ENC-639 item 7) by the cheapest preset price or the largest
 * preset context; assets without parseable data sort last.
 */
internal fun List<ApiModelAssetUi>.sortedApiForPicker(sort: AssignmentPickerSort): List<ApiModelAssetUi> =
    when (sort) {
        AssignmentPickerSort.Name -> sortedBy { it.displayName.lowercase() }
        AssignmentPickerSort.Price ->
            sortedWith(
                compareBy<ApiModelAssetUi> { it.minPromptPrice() == null }
                    .thenBy { it.minPromptPrice() }
                    .thenBy { it.displayName.lowercase() },
            )
        AssignmentPickerSort.Context ->
            sortedWith(
                compareBy<ApiModelAssetUi> { it.maxContext() == null }
                    .thenByDescending { it.maxContext() }
                    .thenBy { it.displayName.lowercase() },
            )
    }

/**
 * Sorts local assets (ENC-639 item 7). Local assets carry no price, so price sort
 * keeps the incoming order; context sort uses the largest preset context.
 */
internal fun List<LocalModelAssetUi>.sortedLocalForPicker(sort: AssignmentPickerSort): List<LocalModelAssetUi> =
    when (sort) {
        AssignmentPickerSort.Name -> sortedBy { it.friendlyName.lowercase() }
        AssignmentPickerSort.Price -> this
        AssignmentPickerSort.Context ->
            sortedWith(
                compareBy<LocalModelAssetUi> { it.maxContext() == null }
                    .thenByDescending { it.maxContext() }
                    .thenBy { it.friendlyName.lowercase() },
            )
    }
