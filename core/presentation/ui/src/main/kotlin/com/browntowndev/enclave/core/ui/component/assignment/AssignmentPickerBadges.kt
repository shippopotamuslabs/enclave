package com.browntowndev.enclave.core.ui.component.assignment

import java.util.Locale

internal fun ProvidedModelAssetUi.providedPickerBadges(): List<String> =
    capabilityBadges(isVision = isMultimodal, isReasoning = isReasoningCapable())

internal fun ApiModelAssetUi.apiPickerBadges(): List<String> =
    capabilityBadges(
        isVision = configurations.any { it.isMultimodal },
        isReasoning = configurations.any { it.isReasoningCapable() },
    )

internal fun LocalModelAssetUi.localPickerBadges(): List<String> =
    capabilityBadges(
        isVision = isMultimodal,
        isReasoning = configurations.any { it.isReasoningCapable() },
    )

internal fun ApiModelConfigUi.apiConfigPickerBadges(): List<String> =
    capabilityBadges(isVision = isMultimodal, isReasoning = isReasoningCapable())

internal fun LocalModelConfigUi.localConfigPickerBadges(): List<String> =
    capabilityBadges(isVision = false, isReasoning = isReasoningCapable())

private fun formatCompactContextLength(contextLength: Int): String =
    when {
        contextLength % 1_000_000 == 0 -> "${contextLength / 1_000_000}M"
        contextLength % 1_000 == 0 -> "${contextLength / 1_000}K"
        else -> String.format(Locale.US, "%,d", contextLength)
    }

/** Footer detail for a Provided row in the chat picker; null when no data exists. */
internal fun ProvidedModelAssetUi.pickerFooterDetail(): String? {
    val contextPart = if (contextLength > 0) "${formatCompactContextLength(contextLength)} context" else null
    val pricePart =
        if (promptUsdPerMillion > 0.0 || completionUsdPerMillion > 0.0) {
            "$promptUsdPerMillion/$completionUsdPerMillion per M"
        } else {
            null
        }
    return listOfNotNull(contextPart, pricePart).joinToString(" • ").takeIf { it.isNotBlank() }
}
